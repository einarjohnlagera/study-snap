package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.NullNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
class ClassBStructuralBaselineT1FrbPipelineTest {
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
    private static final String SUCCESS = "SUCCESS";
    private static final String UNMETERED = "UNMETERED";
    private static final String CONTENT_FIELD = "content";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final String CASES_FIELD = "cases";
    private static final String CASE_ID_FIELD = "caseId";
    private static final String ID_FIELD = "id";
    private static final String STATE_FIELD = "state";
    private static final String FINAL_SUCCESS_FIELD = "finalSuccess";
    private static final String FAILURE_CLASS_FIELD = "failureClass";
    private static final String CALLS_FIELD = "llmCalls";
    private static final String OUTCOME_FIELD = "outcome";
    private static final String ATTEMPT_FIELD = "attempt";
    private static final String LATENCY_FIELD = "latencyMs";
    private static final String HTTP_STATUS_FIELD = "httpStatus";
    private static final String MANIFEST_HASH_FIELD = "manifestRowSha256";
    private static final String OUTPUT_HASH_FIELD = "deliveredOutputSha256";
    private static final String FILE_HASH_FIELD = "deliveredOutputsFileSha256";
    private static final String FIRST_CLEAN_FIELD = "firstAttemptClean";
    private static final String RESERVE_PREFIX = "reserve-";
    private static final String REASON_CODE_FIELD = "reasonCode";
    private static final String FAILED_STATE = "FAILED";
    private static final String ARM_FIELD = "arm";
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
            for (int i = 1; i < 30; i++) pairedReserve.add(RESERVE_PREFIX + i);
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
            for (int i = 0; i < 30; i++) reserveIds.add(RESERVE_PREFIX + i);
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
                if (PAIRED.equals(item.path(CASE_ID_FIELD).asText())) filtered.add(item);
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
            if (critical) row.put(REASON_CODE_FIELD, "CRITICAL_MISLEADING");
            else row.putNull(REASON_CODE_FIELD);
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
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!id.equals(row.path(ID_FIELD).asText())) continue;
            row.put(STATE_FIELD, FAILED_STATE).put(FINAL_SUCCESS_FIELD, false).put(FIRST_CLEAN_FIELD, false)
                    .put(FAILURE_CLASS_FIELD, failure);
            if (SHORT.equals(failure)) row.put("deliveredQuestionCount", 0);
            ArrayNode calls = (ArrayNode) row.path(CALLS_FIELD);
            calls.removeAll();
            if (signal != null) calls.addObject().put(OUTCOME_FIELD, signal).put(ATTEMPT_FIELD, 1)
                    .put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 200);
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, TIP,
                    receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                    CaseArmOutcome.State.FAILED, failure, null));
            for (int i = 0; i < outputs.size(); i++)
                if (id.equals(JSON.readTree(outputs.get(i)).path(CASE_ID_FIELD).asText())) outputs.set(i, line);
            row.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(arm.delivered(), String.join(NEWLINE, outputs) + NEWLINE);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(arm.delivered()));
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

    private enum BaselineDefect {
        FAILED_ROW, NOT_FINAL_SUCCESS, STRAY_CLASS, FAILED_LINE, INCONCLUSIVE_ROW,
        ABSENT_ROW, UNMETERED_CALL, NO_SUCCESS_CALL, ARRAY_CONTENT, NULL_CONTENT, BLANK_TEXT
    }

    private static void changeBaseline(ResultsPipeline.ArmFiles arm, BaselineDefect defect) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        ArrayNode cases = (ArrayNode) receipt.path(CASES_FIELD);
        List<String> lines = new ArrayList<>(Files.readAllLines(arm.delivered()));
        for (int i = 0; i < cases.size(); i++) {
            ObjectNode row = (ObjectNode) cases.get(i);
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            switch (defect) {
                case FAILED_ROW -> row.put(STATE_FIELD, FAILED_STATE);
                case NOT_FINAL_SUCCESS -> row.put(FINAL_SUCCESS_FIELD, false);
                case STRAY_CLASS -> row.put(FAILURE_CLASS_FIELD, SCHEMA);
                case INCONCLUSIVE_ROW -> row.put(STATE_FIELD, "INCONCLUSIVE");
                case UNMETERED_CALL -> ((ArrayNode) row.path(CALLS_FIELD)).addObject()
                        .put(OUTCOME_FIELD, UNMETERED).put(ATTEMPT_FIELD, 2)
                        .put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 0);
                case NO_SUCCESS_CALL -> ((ObjectNode) row.path(CALLS_FIELD).get(0))
                        .put(OUTCOME_FIELD, SCHEMA);
                case ABSENT_ROW -> {
                    cases.remove(i);
                    lines.removeIf(line -> {
                        try { return CASE.equals(JSON.readTree(line).path(CASE_ID_FIELD).asText()); }
                        catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    });
                }
                case FAILED_LINE, ARRAY_CONTENT, NULL_CONTENT, BLANK_TEXT -> {
                    for (int j = 0; j < lines.size(); j++) {
                        JsonNode original = JSON.readTree(lines.get(j));
                        if (!CASE.equals(original.path(CASE_ID_FIELD).asText())) continue;
                        JsonNode content = switch (defect) {
                            case ARRAY_CONTENT -> JSON.createArrayNode().add("advice");
                            case NULL_CONTENT -> NullNode.instance;
                            case BLANK_TEXT -> JSON.valueToTree(" ");
                            default -> original.path(CONTENT_FIELD);
                        };
                        CaseArmOutcome.State state = defect == BaselineDefect.FAILED_LINE
                                ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
                        String revised = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, TIP,
                                receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                                state, state == CaseArmOutcome.State.FAILED ? SCHEMA : null, content));
                        lines.set(j, revised);
                        row.put(OUTPUT_HASH_FIELD,
                                FreezeRecord.sha256(revised.getBytes(StandardCharsets.UTF_8)));
                    }
                }
            }
            break;
        }
        Files.writeString(arm.delivered(), String.join(NEWLINE, lines) + NEWLINE);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(arm.delivered()));
        JSON.writeValue(arm.receipt().toFile(), receipt);
    }

    private static void recoverBaseline(ResultsPipeline.ArmFiles arm) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            row.put(FIRST_CLEAN_FIELD, false);
            ((ObjectNode) row.path(CALLS_FIELD).get(0)).put(OUTCOME_FIELD, SCHEMA);
            ((ArrayNode) row.path(CALLS_FIELD)).addObject().put(OUTCOME_FIELD, SUCCESS)
                    .put(ATTEMPT_FIELD, 1).put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 200)
                    .put("groupId", CASE + "-cretry-1");
        }
        JSON.writeValue(arm.receipt().toFile(), receipt);
    }

    private static void assertConfirmed(ResultsPipeline.Result result) {
        var record = row(result, CASE);
        var route = result.routes().get(ROUTE);
        var workflow = route.workflows().get(TIP);
        assertThat(record.baseline().structuralSuccess()).isTrue();
        assertThat(record.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(record.candidate().structuralSuccess()).isFalse();
        assertThat(RouteVerdictCalculator.recheckTreatment(record.candidate(), RECHECKS, true, true))
                .isEqualTo("REPRODUCED");
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(route.failedTiers()).containsExactly(RouteVerdictCalculator.Tier.T1);
        assertThat(route.inconclusiveTiers()).containsExactlyInAnyOrder(
                RouteVerdictCalculator.Tier.T1, RouteVerdictCalculator.Tier.T2);
        assertThat(workflow.candidateOnlyT1()).isEqualTo(1);
        assertThat(row(result, PAIRED).baseline().evidence())
                .isEqualTo(RouteVerdictCalculator.Evidence.SCORED);
        assertThat(row(result, PAIRED).baseline().structuralSuccess()).isFalse();
    }

    @Test void reproducedSchemaWithTextBaselineFailsCandidateOnlyT1() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(
                rechecked(fixture.run(), false, SCHEMA), fixture.frb());
        assertConfirmed(result);
        assertThat(fixture.frb().bundle().evidence().excludedCaseIds()).contains(CASE);
    }

    @Test void recoveredConsistencyRetryBaselineAlsoConfirmsT1() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.FrbRunInput run = rechecked(fixture.run(), false, SCHEMA);
        recoverBaseline(run.baseline41());
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertConfirmed(result);
        Stage1Receipt.CaseRow baseline = Stage1Receipt.read(run.baseline41().receipt()).cases().stream()
                .filter(item -> CASE.equals(item.id())).findFirst().orElseThrow();
        assertThat(baseline.firstAttemptClean()).isFalse();
        assertThat(baseline.finalSuccess()).isTrue();
    }

    @ParameterizedTest @EnumSource(BaselineDefect.class)
    void oneBaselineDefectKeepsCandidateOnlyT1Inconclusive(BaselineDefect defect) throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.FrbRunInput run = rechecked(fixture.run(), false, SCHEMA);
        changeBaseline(run.baseline41(), defect);
        if (defect == BaselineDefect.NULL_CONTENT) {
            DeliveredOutputs.Line line = DeliveredOutputs.read(run.baseline41().delivered(),
                    Stage1Receipt.read(run.baseline41().receipt())).stream()
                    .filter(item -> CASE.equals(item.caseId())).findFirst().orElseThrow();
            assertThat(line.content()).isInstanceOf(NullNode.class);
        }
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(row(result, CASE).baseline().structuralSuccess()).isFalse();
        assertThat(row(result, CASE).candidate().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).candidateOnlyT1()).isZero();
    }

    @Test void mixedRechecksLeaveCandidateOnlyT1Inconclusive() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(
                rechecked(fixture.run(), false, SHORT), fixture.frb());
        assertThat(row(result, CASE).baseline().structuralSuccess()).isTrue();
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).candidateOnlyT1()).isZero();
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).unresolvedCaseIdsByCause())
                .containsKey("INCOMPLETE_RECHECK");
    }

    @Test void exclusionWithoutRecheckClearsBothStructuralFlags() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        fail(fixture.run().candidate(), CASE, SCHEMA, SCHEMA);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(row(result, CASE).baseline().structuralSuccess()).isFalse();
        assertThat(row(result, CASE).candidate().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(TIP).candidateOnlyT1()).isZero();
    }

    @Test void absentBaselineOutputDoesNotGainFlagFromExclusion() throws Exception {
        Fixture fixture = fixture(2, false, false, false, false);
        ResultsPipeline.FrbRunInput run = rechecked(fixture.run(), false, SCHEMA);
        changeBaseline(run.baseline41(), BaselineDefect.ABSENT_ROW);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(row(result, CASE).baseline().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
    }
}
