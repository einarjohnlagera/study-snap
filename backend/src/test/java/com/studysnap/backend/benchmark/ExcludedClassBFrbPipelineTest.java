package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pins excluded class-B primary and reserve outcomes through the real FRB entry point. */
class ExcludedClassBFrbPipelineTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String TIP = "STUDY_TIP";
    private static final String PAIRED = "tip";
    private static final String CASE = "tip-1";
    private static final String RESERVE_CASE = "reserve-0";
    private static final String CLASS_A_ONE = "a-one";
    private static final String CLASS_A_TWO = "a-two";
    private static final String PRIMARY_EXPORT = "CLASS_B_PRIMARY";
    private static final String RESERVE_EXPORT = "CLASS_B_RESERVE:" + TIP;
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String SCHEMA = "SCHEMA_OR_PARSE";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String UNKNOWN = "INPUT_COUNT_MISMATCH";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String OPENED = "2026-11-16T00:05:00Z";
    private static final String DECIDED = "2026-11-16T00:02:00Z";
    private static final String RESERVE_LOCKED = "2026-11-16T00:04:00Z";
    private static final String RESERVE_OPENED = "2026-11-16T00:06:00Z";
    private static final String NEWLINE = "\n";
    private static final int RECHECKS = 2;
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;
    private int index;

    private record Export(AdjudicatedLoaded facts, Path seal, Path lock, Path reserveLock,
                          Path scores, Path packets, Path access, Path exclusions) {}
    private record Fixture(ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb,
                           AdjudicatedLoaded primary, ReserveDecisionRecord.WorkflowDecision decision) {}

    private static Set<String> ids(int count) {
        Set<String> ids = new LinkedHashSet<>();
        ids.add(PAIRED);
        for (int i = 1; i < count; i++) ids.add("tip-" + i);
        return ids;
    }

    private Fixture fixture(int count, boolean drawn, boolean excludedReserve, boolean critical)
            throws Exception {
        return fixture(count, drawn, excludedReserve, critical, true);
    }

    private Fixture fixture(int count, boolean drawn, boolean excludedReserve, boolean critical,
            boolean failBaseline)
            throws Exception {
        Path root = temp.resolve("fixture-" + ++index);
        FrbPipelineTest harness = new FrbPipelineTest();
        harness.temp = root;
        FrbPipelineTest.Fixture base = harness.fixture(drawn, 0, 1, false, false, false, count);
        Set<String> primaryIds = ids(count);
        Set<String> excluded = new LinkedHashSet<>(primaryIds);
        excluded.remove(PAIRED);
        if (failBaseline) for (String id : excluded) fail(base.run().baseline41(), id, SCHEMA, SCHEMA);
        Export reserveExport = null;
        if (excludedReserve) {
            Set<String> pairedReserve = new LinkedHashSet<>();
            for (int i = 1; i < 30; i++) pairedReserve.add("reserve-" + i);
            reserveExport = export(root.resolve("class-b-reserve-excluded"), true, pairedReserve,
                    Set.of(RESERVE_CASE), false, null, null, null);
            fail(base.run().reserves().get(TIP).baseline(), RESERVE_CASE, SCHEMA, SCHEMA);
        }
        ResultsPipeline.ReserveExport boundReserve = excludedReserve
                ? new ResultsPipeline.ReserveExport(TIP, reserveExport.access(), reserveExport.seal(),
                    reserveExport.reserveLock(), reserveExport.lock(), reserveExport.scores().getParent(),
                    reserveExport.packets(), reserveExport.scores(), SCORERS,
                    reserveExport.exclusions(), FreezeRecord.sha256(reserveExport.exclusions()))
                : base.frb().provenance().reserves().get(TIP);
        Export primary = export(root.resolve("class-b-excluded"), false, Set.of(PAIRED), excluded,
                critical, drawn ? boundReserve.lockForPrimaryOpening() : null,
                drawn ? boundReserve.sealFile() : null,
                drawn ? boundReserve.findingsDirectory() : null);
        anchorFreeze(base.run(), excludedReserve);
        ClassBScoreFiles.Validated scores = ClassBScoreFiles.validate(primary.scores(),
                ReserveDecisionRecord.manifestFromPackets(primary.packets()), SCORERS);
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(
                primary.packets(), scores, EvidenceMapping.load(base.run().mapping()), Set.of(TIP));
        Path decisionFile = root.resolve("excluded-decision.json");
        ReserveDecisionRecord.create(decisionFile, decisions, LockRecord.load(primary.lock()),
                primary.lock(), primary.scores(), primary.packets(), primary.seal(), DECIDED);
        assertThat(decisions.getFirst().reserveDrawn()).isEqualTo(drawn);

        AdjudicatedLoaded original = base.frb().bundle().evidence();
        AdjudicatedLoaded classA = part(original, Set.of(CLASS_A_ONE, CLASS_A_TWO));
        List<FrbEvidenceBundle.ReservePart> reserves = new ArrayList<>();
        Map<String, ResultsPipeline.ReserveExport> reserveLogs = base.frb().provenance().reserves();
        if (drawn) {
            Set<String> reserveIds = new LinkedHashSet<>();
            for (int i = 0; i < 30; i++) reserveIds.add("reserve-" + i);
            AdjudicatedLoaded reserve = excludedReserve ? reserveExport.facts() : part(original, reserveIds);
            reserves.add(new FrbEvidenceBundle.ReservePart(TIP, reserve, reserveIds));
        }
        FrbEvidenceBundle bundle = FrbEvidenceBundle.assemble(List.of(classA), primary.facts(), reserves,
                Set.of(CLASS_A_ONE, CLASS_A_TWO), primaryIds, ReserveDecisionRecord.load(decisionFile), Set.of(TIP));
        List<ResultsPipeline.PrimaryExport> provenance = new ArrayList<>();
        for (ResultsPipeline.PrimaryExport originalExport : base.frb().provenance().primaries().subList(0, 2)) {
            if (!excludedReserve) {
                provenance.add(originalExport);
                continue;
            }
            Path access = originalExport.sealFile().getParent().resolve("excluded-reserve-access.jsonl");
            ArmKeyAccess.open(originalExport.sealFile().getParent().resolve("key.jsonl"),
                    originalExport.sealFile(), List.of(
                        new ArmKeyAccess.LockBinding(originalExport.lockFile(), originalExport.sealFile(),
                                originalExport.findingsDirectory()),
                        new ArmKeyAccess.LockBinding(boundReserve.lockForPrimaryOpening(),
                                boundReserve.sealFile(), boundReserve.findingsDirectory())),
                    Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE), access, OPENED,
                    "excluded reserve class A opening");
            provenance.add(new ResultsPipeline.PrimaryExport(access, originalExport.sealFile(),
                    originalExport.lockFile(), originalExport.findingsDirectory(),
                    originalExport.exclusionsFileOrNull(), originalExport.expectedExclusionsSha256OrNull()));
        }
        provenance.add(new ResultsPipeline.PrimaryExport(primary.access(), primary.seal(), primary.lock(),
                primary.scores().getParent(), primary.exclusions(),
                primary.exclusions() == null ? null : FreezeRecord.sha256(primary.exclusions())));
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(bundle, decisionFile,
                new ResultsPipeline.ReserveVerification(primary.packets(), primary.seal(), primary.scores(),
                        SCORERS, Set.of(TIP), primary.lock()),
                new ResultsPipeline.ProvenanceLogs(provenance,
                        drawn ? Map.of(TIP, boundReserve) : reserveLogs));
        ResultsPipeline.FrbRunInput run = base.run();
        if (drawn && !excluded.isEmpty()) {
            Path dispositions = root.resolve("paired-only-dispositions.json");
            ArrayNode filtered = JSON.createArrayNode();
            for (JsonNode item : JSON.readTree(run.ownerDispositions().toFile()))
                if (PAIRED.equals(item.path("caseId").asText())) filtered.add(item);
            JSON.writeValue(dispositions.toFile(), filtered);
            run = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                    run.manifests(), run.baselineMini(), run.baseline41(), run.candidate(), run.reserves(),
                    run.compatibilityReports(), run.headCommitTime(), dispositions, run.report(), run.synthetic());
        }
        return new Fixture(run, frb, primary.facts(), decisions.getFirst());
    }

    private static AdjudicatedLoaded part(AdjudicatedLoaded all, Set<String> ids) {
        Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>();
        all.byCaseArm().forEach((key, value) -> {
            if (ids.contains(key.substring(0, key.indexOf('\0')))) facts.put(key, value);
        });
        Map<String, Integer> widths = new LinkedHashMap<>();
        ids.forEach(id -> widths.put(id, all.requestedQuestionsByCaseId().get(id)));
        return new AdjudicatedLoaded(facts, Set.of(), widths, Map.of());
    }

    private Export export(Path root, boolean reserve, Set<String> paired, Set<String> excluded,
            boolean criticalCandidate, Path reserveLock, Path reserveSeal, Path reserveFindings) throws Exception {
        List<ClassBCaseManifest.Case> cases = new ArrayList<>();
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (String id : paired) {
            cases.add(new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                    "synthetic", reserve, LearnerLevel.COLLEGE,
                    List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                    null, null, null, null, null, null, null, null));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.BASELINE, "Answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        }
        SortedMap<String, SortedSet<String>> arms = new TreeMap<>();
        List<PlacementSidecar.Excluded> omissions = new ArrayList<>();
        for (String id : excluded) {
            arms.put(id, new TreeSet<>(Set.of("CANDIDATE")));
            omissions.add(new PlacementSidecar.Excluded(id, REASON));
        }
        Path packets = root.resolve("packets");
        Path key = root.resolve("arm-key.jsonl");
        var sealed = ClassBBlindPacketExport.exportSealed(cases, outputs, packets, key,
                reserve ? RESERVE_EXPORT : PRIMARY_EXPORT,
                placementSecret(reserve), placementSecret(reserve).commitment(), null,
                PlacementSidecar.FILE_WRITER, omissions, true, arms);
        Path scoreFile = root.resolve("findings/scores.jsonl");
        Files.createDirectories(scoreFile.getParent());
        List<String> rows = new ArrayList<>();
        for (ClassBScoreAggregator.Key item : sealed.export().armKey()) {
            boolean critical = criticalCandidate && item.arm() == ClassBScoreAggregator.Arm.CANDIDATE;
            ObjectNode row = JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", TIP).put("round", 1)
                    .put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", !critical).put("critical", critical)
                    .put("borderline", false).put("adjudication", false);
            if (critical) row.put("reasonCode", "CRITICAL_MISLEADING");
            else row.putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.write(scoreFile, rows);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, PlacementSidecar.beside(key));
        Path lock;
        Path reserveOwnLock = null;
        if (reserve) {
            ArmKeySeal.Seal loaded = ArmKeySeal.load(seal);
            lock = root.resolve("primary-lock.json");
            reserveOwnLock = root.resolve("reserve-lock.json");
            LockRecord.create(lock, LockRecord.Kind.PRIMARY, loaded.workflowStems(), List.of(scoreFile),
                    loaded, seal, files -> {}, RESERVE_LOCKED);
            LockRecord.create(reserveOwnLock, LockRecord.Kind.RESERVE, loaded.workflowStems(),
                    List.of(scoreFile), loaded, seal, files -> {}, RESERVE_LOCKED);
        } else lock = ArmKeyGateFixtures.lock(root, seal, scoreFile, LockRecord.Kind.PRIMARY);
        List<ArmKeyAccess.LockBinding> bindings = new ArrayList<>();
        bindings.add(ArmKeyGateFixtures.binding(lock, seal, scoreFile));
        if (reserveLock != null) bindings.add(new ArmKeyAccess.LockBinding(reserveLock, reserveSeal,
                reserveFindings));
        Path access = root.resolve("access.jsonl");
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(key, seal, bindings,
                reserveLock == null ? Set.of(LockRecord.Kind.PRIMARY)
                        : Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE),
                access, reserve ? RESERVE_OPENED : OPENED, "excluded class B FRB pin");
        ClassBScoreFiles.Validated validated = ClassBScoreFiles.validate(scoreFile,
                ReserveDecisionRecord.manifestFromPackets(packets), SCORERS);
        Path exclusions = sealed.exclusionsFileOrNull();
        AdjudicatedLoaded facts = ClassBAdjudicatedConverter.classB(opened,
                reserve ? ClassBAdjudicatedConverter.ExportKind.RESERVE
                        : ClassBAdjudicatedConverter.ExportKind.PRIMARY,
                validated, EvidenceMapping.load(Path.of("src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json")),
                PairMap.fromPackets(packets), Set.of(TIP), union(paired, excluded),
                new ClassBAdjudicatedConverter.ArmLabels(LUNA, ignored -> PAID),
                new ClassBAdjudicatedConverter.Exclusions(exclusions,
                        exclusions == null ? null : FreezeRecord.sha256(exclusions)));
        return new Export(facts, seal, lock, reserveOwnLock, scoreFile, packets, access, exclusions);
    }

    private static Set<String> union(Set<String> left, Set<String> right) {
        Set<String> result = new LinkedHashSet<>(left);
        result.addAll(right);
        return result;
    }

    private static PlacementSecret placementSecret(boolean reserve) {
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i + (reserve ? 1 : 0));
        return new PlacementSecret(bytes);
    }

    private static void anchorFreeze(ResultsPipeline.FrbRunInput run, boolean reserve) throws Exception {
        FreezeRecord old = FreezeRecord.load(run.freeze());
        FreezeRecord anchored = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                old.parametersSha256(), old.manifests(), old.prompts(), old.arms(),
                old.baselineModelsByRoute(), old.ownerApprovalDate(), old.recheckEligibleFailureClasses(),
                old.evidenceMappingSha256(), old.compatibilitySuites(), old.costForecastUsdPerDeliveredCase(),
                reserve ? Map.of(PRIMARY_EXPORT, placementSecret(false).commitment(),
                        RESERVE_EXPORT, placementSecret(true).commitment())
                        : Map.of(PRIMARY_EXPORT, placementSecret(false).commitment()));
        JSON.writeValue(run.freeze().toFile(), anchored);
        Files.writeString(IntegritySupport.detached(run.freeze()), FreezeRecord.sha256(run.freeze()));
        String hash = FreezeRecord.sha256(run.freeze());
        List<ResultsPipeline.ArmFiles> arms = new ArrayList<>(List.of(
                run.baselineMini(), run.baseline41(), run.candidate()));
        run.reserves().values().forEach(pair -> {
            arms.add(pair.baseline());
            arms.add(pair.candidate());
        });
        for (ResultsPipeline.ArmFiles arm : arms) {
            ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
            receipt.put("freezeSha256", hash);
            JSON.writeValue(arm.receipt().toFile(), receipt);
        }
    }

    private static void fail(ResultsPipeline.ArmFiles arm, String id, String failure,
            String signal) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        List<String> outputs = new ArrayList<>(Files.readAllLines(arm.delivered()));
        for (JsonNode item : receipt.path("cases")) {
            ObjectNode row = (ObjectNode) item;
            if (!id.equals(row.path("id").asText())) continue;
            row.put("state", "FAILED").put("finalSuccess", false).put("firstAttemptClean", false)
                    .put("failureClass", failure);
            if (SHORT.equals(failure)) row.put("deliveredQuestionCount", 0);
            ArrayNode calls = (ArrayNode) row.path("llmCalls");
            calls.removeAll();
            if (signal != null) calls.addObject().put("outcome", signal).put("attempt", 1)
                    .put("latencyMs", 1).put("httpStatus", 200);
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, TIP,
                    receipt.path("arm").asText(), row.path("manifestRowSha256").asText(), 0,
                    CaseArmOutcome.State.FAILED, failure, null));
            for (int i = 0; i < outputs.size(); i++)
                if (id.equals(JSON.readTree(outputs.get(i)).path("caseId").asText())) outputs.set(i, line);
            row.put("deliveredOutputSha256", FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(arm.delivered(), String.join(NEWLINE, outputs) + NEWLINE);
        receipt.put("deliveredOutputsFileSha256", FreezeRecord.sha256(arm.delivered()));
        JSON.writeValue(arm.receipt().toFile(), receipt);
    }

    private ResultsPipeline.FrbRunInput rechecked(ResultsPipeline.FrbRunInput run, boolean baseline,
            String secondClass) throws Exception {
        ResultsPipeline.ArmFiles arm = baseline ? run.baseline41() : run.candidate();
        fail(arm, CASE, SCHEMA, SCHEMA);
        Stage1Receipt parsed = Stage1Receipt.read(arm.receipt());
        Stage1Receipt.CaseRow row = parsed.cases().stream().filter(item -> CASE.equals(item.id()))
                .findFirst().orElseThrow();
        Path directory = temp.resolve("rechecks-" + ++index);
        List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
        for (int i = 1; i <= RECHECKS; i++) {
            String kind = i == RECHECKS ? secondClass : SCHEMA;
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, TIP,
                    parsed.arm(), row.manifestRowSha256(), i, CaseArmOutcome.State.FAILED, kind, null));
            Path output = directory.resolve(CASE).resolve("recheck-" + i).resolve("delivered-outputs.jsonl");
            Files.createDirectories(output.getParent());
            Files.writeString(output, line + NEWLINE);
            repeats.add(new RecheckReceipt.Repeat(i, kind, RouteVerdictCalculator.Evidence.SCORED,
                    null, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    FreezeRecord.sha256(output)));
        }
        Path receipt = directory.resolve("receipt.json");
        new RecheckReceipt(parsed.head(), parsed.freezeSha256(), parsed.arm(), parsed.model(),
                Set.of(SCHEMA), List.of(new RecheckReceipt.Case(CASE, SCHEMA, repeats)),
                parsed.caseSetSha256()).write(receipt);
        ResultsPipeline.ArmFiles changed = new ResultsPipeline.ArmFiles(arm.receipt(), arm.delivered(),
                receipt, directory);
        return new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                run.manifests(), run.baselineMini(), baseline ? changed : run.baseline41(),
                baseline ? run.candidate() : changed, run.reserves(), run.compatibilityReports(),
                run.headCommitTime(), run.ownerDispositions(), run.report(), run.synthetic());
    }

    private static RouteVerdictCalculator.CaseRecord row(ResultsPipeline.Result result, String id) {
        return result.caseRecords().get(ROUTE).stream().filter(item -> id.equals(item.id()))
                .findFirst().orElseThrow();
    }

    @Test void reproducedBaselineFailureKeepsUnscoredClassBPair() throws Exception {
        Fixture fixture = fixture(2, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(rechecked(fixture.run(), true, SCHEMA), fixture.frb());
        var record = row(result, CASE);
        var route = result.routes().get(ROUTE);
        var workflow = route.workflows().get(TIP);
        assertThat(record.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(record.candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(record.baseline().unresolvedQuestions()).isEqualTo(1);
        assertThat(record.candidate().unresolvedQuestions()).isEqualTo(1);
        assertThat(RouteVerdictCalculator.recheckTreatment(record.baseline(), RECHECKS, false, true))
                .isEqualTo("REPRODUCED");
        assertThat(workflow.candidateOnlyT1()).isZero();
        assertThat(workflow.missingPairs()).isEqualTo(1);
        assertThat(workflow.frb().unresolvedCases()).isEqualTo(1);
        assertThat(workflow.frb().unresolvedReasonsByCaseId()).isNull();
        assertThat(workflow.unresolvedCaseIdsByCause()).containsKeys("CONFIRMED_T1", "UNSCORABLE");
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(route.failedTiers()).isEmpty();
        assertThat(route.inconclusiveTiers()).containsExactlyInAnyOrder(
                RouteVerdictCalculator.Tier.T1, RouteVerdictCalculator.Tier.T2);
        JsonNode report = JSON.readTree(result.report().toFile());
        assertThat(report.path("excludedFixtureIdsInconclusive").toString()).contains(CASE);
        assertThat(report.path("excludedFixtureEvidence").has(CASE)).isFalse();
    }

    @Test void reproducedCandidateFailureWithStructuralBaselineFailsT1() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(rechecked(fixture.run(), false, SCHEMA), fixture.frb());
        var record = row(result, CASE);
        var route = result.routes().get(ROUTE);
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(route.failedTiers()).containsExactly(RouteVerdictCalculator.Tier.T1);
        assertThat(route.inconclusiveTiers()).containsExactlyInAnyOrder(
                RouteVerdictCalculator.Tier.T1, RouteVerdictCalculator.Tier.T2);
        assertThat(route.workflows().get(TIP).candidateOnlyT1()).isEqualTo(1);
        assertThat(record.baseline().structuralSuccess()).isTrue();
        assertThat(record.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(RouteVerdictCalculator.recheckTreatment(row(result, CASE).candidate(), RECHECKS, true, true))
                .isEqualTo("REPRODUCED");
    }

    @Test void differentFailureClassesLeaveIncompleteRecheck() throws Exception {
        Fixture fixture = fixture(2, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(rechecked(fixture.run(), true, SHORT), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).unresolvedCaseIdsByCause())
                .containsKey("INCOMPLETE_RECHECK");
    }

    @Test void unrecheckedExclusionReplacesBothArms() throws Exception {
        Fixture fixture = fixture(2, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        var record = row(result, CASE);
        assertThat(record.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.MISSING);
        assertThat(record.candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.MISSING);
        assertThat(record.candidate().unresolvedQuestions()).isEqualTo(1);
        assertThat(record.candidate().unusable()).isFalse();
        assertThat(record.candidate().unattributedFailure()).isFalse();
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).frb().unresolvedReasonsByCaseId()).isNull();
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).unresolvedCaseIdsByCause())
                .containsKey("MISSING");
        assertThat(JSON.readTree(result.report().toFile()).path("excludedFixtureEvidence").path(CASE).asText())
                .isEqualTo("MISSING");
    }

    @Test void nineModelFailuresStillFailT1AfterExclusionReplacement() throws Exception {
        Fixture fixture = fixture(10, false, false, false, false);
        for (String id : ids(10)) if (!id.equals(PAIRED)) fail(fixture.run().candidate(), id, SCHEMA, SCHEMA);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(result.routes().get(ROUTE).failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        assertThat(result.caseRecords().get(ROUTE).stream().filter(item -> TIP.equals(item.workflow()))
                .filter(item -> item.candidate().unusable())).hasSize(9);
        assertThat(row(result, CASE).baseline().unusable()).isFalse();
    }

    @Test void nineUnknownFailuresReturnToOwner() throws Exception {
        Fixture fixture = fixture(10, false, false, false, false);
        for (String id : ids(10)) if (!id.equals(PAIRED)) fail(fixture.run().candidate(), id, UNKNOWN, null);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).causes())
                .contains("SYSTEMATIC_FAILURE_UNATTRIBUTED");
        assertThat(row(result, CASE).candidate().unattributedFailure()).isTrue();
        assertThat(row(result, CASE).baseline().unusable()).isFalse();
        assertThat(row(result, CASE).baseline().unattributedFailure()).isFalse();
        assertThat(JSON.readTree(result.report().toFile()).path("deadlineClassification").path(ROUTE).asText())
                .isEqualTo("RETURN_TO_OWNER");
    }

    @Test void pairedPrimaryCountIgnoresExcludedFixtureIds() throws Exception {
        Fixture fixture = fixture(10, false, false, false);
        assertThat(fixture.decision().primaryPairs()).isEqualTo(1);
        assertThat(fixture.decision().primaryUnresolved()).isFalse();
        assertThat(fixture.primary().excludedCaseIds()).hasSize(9);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.caseRecords().get(ROUTE)).hasSize(12);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).missingPairs()).isEqualTo(9);
    }

    @Test void bothUsableArmsWithoutExcludedFactAreRejected() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        // The excluded ID has both usable receipts; only the sealed class-B export lacks its pair.
        assertThatThrownBy(() -> ResultsPipeline.runFrb(fixture.run(), fixture.frb()))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessageContaining("Missing FRB class-B fact");
    }

    @Test void excludedDrawnReserveStaysUnscoredAndMakesReserveGateInconclusive() throws Exception {
        Fixture fixture = fixture(1, true, true, true);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        var workflow = result.routes().get(ROUTE).workflows().get(TIP);
        assertThat(fixture.frb().bundle().evidence().excludedCaseIds()).contains(RESERVE_CASE);
        assertThat(workflow.frb().reserveDrawn()).isTrue();
        assertThat(workflow.frb().reserveGate()).isEqualTo(Tri.INCONCLUSIVE);
        assertThat(workflow.frb().reserveCause()).isNull();
        assertThat(workflow.frb().unresolvedReasonsByCaseId()).isNull();
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(JSON.readTree(result.report().toFile()).path("excludedFixtureIdsInconclusive").toString())
                .contains(RESERVE_CASE);
    }

    @Test void unresolvedPrimaryPreventsEvaluationOfExcludedDrawnReserve() throws Exception {
        Fixture fixture = fixture(2, true, true, true);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        var workflow = result.routes().get(ROUTE).workflows().get(TIP);
        assertThat(workflow.frb().reserveDrawn()).isTrue();
        assertThat(workflow.frb().reserveGate()).isNull();
        assertThat(workflow.frb().reserveCause()).isEqualTo("DRAWN_RESERVE_WITH_UNRESOLVED_PRIMARY");
        assertThat(workflow.frb().unresolvedReasonsByCaseId())
                .containsEntry(CASE, "baseline:MISSING,candidate:MISSING");
        assertThat(workflow.frb().unresolvedCases()).isEqualTo(1);
        assertThat(fixture.frb().bundle().requestedQuestionsByCaseId().keySet().stream()
                .filter(id -> id.startsWith("reserve-"))).hasSize(30);
    }
}
