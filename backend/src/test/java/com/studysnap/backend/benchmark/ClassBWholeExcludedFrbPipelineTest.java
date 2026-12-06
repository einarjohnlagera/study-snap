package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ClassBWholeExcludedFrbPipelineTest {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    private static final String TIP = "STUDY_TIP";
    private static final String ASK = "ASK_COMPANION";
    private static final String ROUTE = "CRITIQUE";
    private static final String BASE_ROUTE = "INTERACTIVE_QUIZ";
    private static final String FAILURE = "SCHEMA_OR_PARSE";
    private static final String UNKNOWN = "INPUT_COUNT_MISMATCH";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String DECIDED = "2026-11-16T00:02:00Z";
    private static final String GENESIS = "2026-11-16T00:05:00Z";
    private static final String REVIEWED = "2026-11-16T00:07:00Z";
    @TempDir Path temp;

    private enum Mode { RECEIPT_FAILURE, UNKNOWN_FAILURE, OPERATIONAL_FAILURE, REFERENCE_FAILURE }
    private record Setup(ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb, Set<String> ids) {}

    private Setup setup(int count, Mode mode) throws Exception {
        FrbPipelineTest source = new FrbPipelineTest();
        source.temp = temp.resolve("source");
        FrbPipelineTest.Fixture base = source.fixture(false, 0);
        ResultsPipeline.FrbRunInput original = base.run();
        ResultsPipeline.FrbInput prior = base.frb();
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(original.parameters().toFile());
        ObjectNode workflows = (ObjectNode) gates.path("workflows");
        ObjectNode added = ((ObjectNode) workflows.path(TIP)).deepCopy();
        added.put("primarySize", count);
        added.put("route", ROUTE);
        workflows.set(ASK, added);
        ((ObjectNode) gates.path("routes")).set(ROUTE,
                IntegritySupport.JSON.valueToTree(Map.of("margin", 0, "workflows", List.of(ASK))));
        ((ArrayNode) gates.path("frb").path("classBWorkflows")).add(ASK);
        Files.write(original.parameters(), IntegritySupport.JSON.writeValueAsBytes(gates));
        detached(original.parameters());
        Files.write(original.repoRoot().resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates.json"),
                Files.readAllBytes(original.parameters()));

        Path primaryManifest = original.manifests().get("classB.primary");
        List<String> manifestLines = new ArrayList<>(Files.readAllLines(primaryManifest));
        Set<String> ids = new HashSet<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            String id = "ask-" + index;
            String line = IntegritySupport.JSON.writeValueAsString(Map.of("fixtureId", id, "workflow", ASK));
            manifestLines.add(line);
            ids.add(id);
            hashes.put(id, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(primaryManifest, String.join("\n", manifestLines) + "\n");
        FreezeRecord old = FreezeRecord.load(original.freeze());
        Map<String, String> manifests = new HashMap<>(old.manifests());
        manifests.put(primaryManifest.toAbsolutePath().toString(), FreezeRecord.sha256(primaryManifest));
        Map<String, FreezeRecord.Arm> arms = new HashMap<>();
        old.arms().forEach((name, arm) -> {
            List<String> names = new ArrayList<>(arm.workflows());
            if (names.contains(TIP)) names.add(ASK);
            arms.put(name, new FreezeRecord.Arm(arm.model(), names));
        });
        Map<String, BigDecimal> costs = new HashMap<>(old.costForecastUsdPerDeliveredCase());
        costs.put(ASK, BigDecimal.ONE);
        Map<String, String> routeArms = new HashMap<>(old.baselineModelsByRoute());
        routeArms.put(ROUTE, old.arms().get(Stage1Receipt.read(original.baseline41().receipt()).arm()).model());
        Map<String, String> suites = new LinkedHashMap<>(old.compatibilitySuites());
        String suite = suites.entrySet().stream().filter(entry -> TIP.equals(entry.getValue()))
                .findFirst().orElseThrow().getKey();
        suites.put(suite, ASK);
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                FreezeRecord.sha256(original.parameters()), manifests, old.prompts(), arms,
                routeArms, old.ownerApprovalDate(), old.recheckEligibleFailureClasses(),
                old.evidenceMappingSha256(), suites, costs, old.placementCommitments());
        Files.write(original.freeze(), JSON.writeValueAsBytes(updated));
        detached(original.freeze());
        String freezeHash = FreezeRecord.sha256(original.freeze());
        String caseSetHash = ResultsPipeline.caseSetHash(ResultsPipeline.loadCases(original.manifests(),
                FreezeRecord.load(original.freeze())));
        restamp(original.baselineMini(), hashes, ids, false, false, mode, freezeHash, caseSetHash);
        restamp(original.baseline41(), hashes, ids, true, false, mode, freezeHash, caseSetHash);
        restamp(original.candidate(), hashes, ids, true, true, mode, freezeHash, caseSetHash);

        ResultsPipeline.ReserveVerification check = prior.verification();
        ClassBScoreFiles.Validated checked = ClassBScoreFiles.validate(check.scoresFile(),
                ReserveDecisionRecord.manifestFromPackets(check.packetDirectory()), check.scorers());
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(
                check.packetDirectory(), checked, EvidenceMapping.load(original.mapping()), Set.of(TIP, ASK));
        Path decision = temp.resolve("decision.json");
        ReserveDecisionRecord.create(decision, decisions, LockRecord.load(check.primaryLockFile()),
                check.primaryLockFile(), check.scoresFile(), check.packetDirectory(), check.sealFile(), DECIDED);
        AdjudicatedLoaded evidence = prior.bundle().evidence();
        java.util.SortedSet<String> excluded = new java.util.TreeSet<>(evidence.excludedCaseIds());
        excluded.addAll(ids);
        Map<String, Integer> widths = new LinkedHashMap<>(evidence.requestedQuestionsByCaseId());
        Map<String, String> reasons = new HashMap<>(evidence.excludedReasons());
        for (String id : ids) {
            widths.put(id, 1);
            reasons.put(id, REASON);
        }
        FrbEvidenceBundle bundle = new FrbEvidenceBundle(new AdjudicatedLoaded(evidence.byCaseArm(),
                excluded, widths, reasons), widths, Map.of(TIP, false, ASK, false), Set.of());
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(bundle, decision,
                new ResultsPipeline.ReserveVerification(check.packetDirectory(), check.sealFile(),
                        check.scoresFile(), check.scorers(), Set.of(TIP, ASK), check.primaryLockFile()),
                prior.provenance());
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(),
                original.freeze(), original.parameters(), original.mapping(), original.manifests(),
                original.baselineMini(), original.baseline41(), original.candidate(), original.reserves(),
                original.compatibilityReports(), original.headCommitTime(), original.ownerDispositions(),
                temp.resolve("report.json"), original.synthetic());
        return new Setup(run, frb, ids);
    }

    private static void restamp(ResultsPipeline.ArmFiles arm, Map<String, String> hashes,
            Set<String> ids, boolean include, boolean newArm, Mode mode,
            String freezeHash, String caseSetHash) throws Exception {
        Stage1Receipt old = Stage1Receipt.read(arm.receipt());
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>(old.cases());
        List<String> outputs = new ArrayList<>(Files.readAllLines(arm.delivered()));
        if (include) for (String id : ids.stream().sorted().toList()) {
            boolean referenceFailure = mode == Mode.REFERENCE_FAILURE;
            boolean fail = referenceFailure ? !newArm : newArm;
            String failure = mode == Mode.UNKNOWN_FAILURE ? UNKNOWN
                    : mode == Mode.OPERATIONAL_FAILURE ? "HTTP_ERROR" : FAILURE;
            JsonNode content = fail ? null : IntegritySupport.JSON.valueToTree("Answer.");
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(id, ASK,
                    old.arm(), hashes.get(id), 0, fail ? CaseArmOutcome.State.FAILED
                    : CaseArmOutcome.State.COMPLETE, fail ? failure : null, content));
            outputs.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, ASK, hashes.get(id), fail ? CaseArmOutcome.State.FAILED
                    : CaseArmOutcome.State.COMPLETE, !fail, !fail, fail ? failure : null,
                    BigDecimal.ZERO, BigDecimal.ZERO,
                    fail && mode == Mode.UNKNOWN_FAILURE ? List.of() : List.of(new Stage1Receipt.Signal(
                            fail ? mode == Mode.OPERATIONAL_FAILURE ? "HTTP_ERROR" : FAILURE : "SUCCESS",
                            1, 1, mode == Mode.OPERATIONAL_FAILURE && fail ? 500 : 200)), List.of("body"),
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
        }
        Files.writeString(arm.delivered(), String.join("\n", outputs) + "\n");
        new Stage1Receipt(old.head(), freezeHash, old.arm(), old.model(), old.stage(),
                old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                caseSetHash, rows, old.triggers(), FreezeRecord.sha256(arm.delivered())).write(arm.receipt());
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    @Test void emptyWorkflowIsInconclusiveAndReported() throws Exception {
        Setup setup = setup(1, Mode.RECEIPT_FAILURE);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(setup.run(), setup.frb());
        var workflow = result.routes().get(ROUTE).workflows().get(ASK);
        assertThat(workflow.frb().reserveDrawn()).isFalse();
        assertThat(workflow.frb().reserveGate()).isNull();
        assertThat(workflow.frb().reserveCause()).isNull();
        assertThat(result.caseRecords().get(ROUTE).stream().filter(row -> ASK.equals(row.workflow()))
                .map(RouteVerdictCalculator.CaseRecord::id)).containsExactly("ask-0");
        assertThat(workflow.unresolvedCaseIdsByCause()).containsEntry("MISSING", new java.util.TreeSet<>(setup.ids()));
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        JsonNode report = IntegritySupport.JSON.readTree(result.report().toFile());
        assertThat(report.path("reserveDecisions").path(ASK).path("primaryPairs").asInt()).isZero();
        assertThat(report.path("reserveDecisions").path(ASK).path("reserveDrawn").asBoolean()).isFalse();
        assertThat(report.path("reserveDecisions").path(ASK).path("primaryUnresolved").asBoolean()).isTrue();
        assertThat(report.path("reserveDecisions").path(ASK).path("excludedPrimaryCount").asInt()).isEqualTo(1);
        JsonNode groups = report.path("whollyExcludedGroups");
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).path("level").asText()).isEqualTo("WORKFLOW");
        assertThat(groups.get(0).path("workflow").asText()).isEqualTo(ASK);
        assertThat(groups.get(0).path("frozenCaseIds").get(0).asText()).isEqualTo("ask-0");
        FrbClassificationInput input = new FrbClassificationInput(Set.of(), Set.of(), Set.of(), Set.of(),
                setup.ids(), false, false, Set.of(), Map.of("NOTE_ADAPTIVE", "NOT_TRIGGERED"), Map.of());
        ResultsPipeline.FrbInput classified = new ResultsPipeline.FrbInput(setup.frb().bundle(),
                setup.frb().reserveRecordFile(), setup.frb().verification(), setup.frb().provenance(),
                Map.of(ROUTE, input));
        ResultsPipeline.runFrb(setup.run(), classified);
        JsonNode classification = IntegritySupport.JSON.readTree(result.report().toFile())
                .path("classification").path(ROUTE);
        assertThat(classification.path("classification").asText()).isEqualTo("RETURN_TO_OWNER");
        assertThat(classification.path("causes").toString()).contains("MISSING")
                .doesNotContain("UNATTRIBUTED_INCONCLUSIVE");
        RouteClassificationInputs.Built built = new RouteClassificationInputs.Built(
                Map.of(ROUTE, result.routes().get(ROUTE)), Map.of(ROUTE, input), Set.of(), Map.of(), Map.of());
        FrbClassification viaInputs = RouteClassificationInputs.classify(built).get(ROUTE);
        assertThat(viaInputs.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(viaInputs.causes()).contains("MISSING").doesNotContain("UNATTRIBUTED_INCONCLUSIVE");
    }

    @Test void receiptFailureAcrossFrozenDenominatorFailsFirstTier() throws Exception {
        Setup setup = setup(10, Mode.RECEIPT_FAILURE);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(setup.run(), setup.frb());
        assertThat(result.routes().get(ROUTE).failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        assertThat(result.caseRecords().get(ROUTE).stream().filter(row -> ASK.equals(row.workflow()))
                .filter(row -> row.candidate().unusable())).hasSize(10);
        JsonNode classification = IntegritySupport.JSON.readTree(result.report().toFile())
                .path("classification").path(ROUTE);
        assertThat(classification.path("classification").asText()).isEqualTo("RETURN_TO_OWNER");
        assertThat(classification.path("causes").toString()).contains("T1");
    }

    @Test void unknownFailureAcrossFrozenDenominatorReturnsToOwner() throws Exception {
        Setup setup = setup(10, Mode.UNKNOWN_FAILURE);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(setup.run(), setup.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(ASK).causes())
                .contains("SYSTEMATIC_FAILURE_UNATTRIBUTED");
        assertThat(IntegritySupport.JSON.readTree(result.report().toFile())
                .path("classification").path(ROUTE).path("classification").asText())
                .isEqualTo("RETURN_TO_OWNER");
    }

    @Test void referenceOnlyFailureDoesNotCount() throws Exception {
        Setup setup = setup(10, Mode.REFERENCE_FAILURE);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(setup.run(), setup.frb());
        assertThat(result.routes().get(ROUTE).workflows().get(ASK).candidateOnlyT1()).isZero();
        assertThat(result.routes().get(ROUTE).failedTiers()).doesNotContain(RouteVerdictCalculator.Tier.T1);
    }

    @Test void operationalFailureAcrossFrozenDenominatorReturnsToOwner() throws Exception {
        Setup setup = setup(10, Mode.OPERATIONAL_FAILURE);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(setup.run(), setup.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(ASK).causes())
                .contains("SYSTEMATIC_FAILURE_UNATTRIBUTED");
        assertThat(IntegritySupport.JSON.readTree(result.report().toFile())
                .path("classification").path(ROUTE).path("classification").asText())
                .isEqualTo("RETURN_TO_OWNER");
    }

    @Test void excludedRouteComposesThroughInputBuilder() throws Exception {
        Setup setup = setup(1, Mode.RECEIPT_FAILURE);
        ResultsPipeline.Result report = ResultsPipeline.runFrb(setup.run(), setup.frb());
        Map<String, FindingsLedger> ledgers = new HashMap<>();
        Map<String, FindingsLedger.ExternalHeads> heads = new HashMap<>();
        int index = 0;
        for (ResultsPipeline.PrimaryExport export : setup.frb().provenance().primaries()) {
            PostLockContext context = new PostLockContext(export.lockFile(), export.findingsDirectory(),
                    export.sealFile().getParent().resolve("packets"), export.sealFile(), setup.run().parameters());
            String hash = context.verify().lockSha256();
            Path root = Files.createDirectories(temp.resolve("ledger-" + index++));
            SafetyFindingStore safety = SafetyFindingStore.init(root.resolve("safety"), context, GENESIS);
            EvidenceDisputeStore disputes = EvidenceDisputeStore.init(root.resolve("disputes"), context, GENESIS);
            ReviewRecordStore reviews = ReviewRecordStore.init(root.resolve("reviews"), context, GENESIS);
            if (LockRecord.load(export.lockFile()).workflows().contains(TIP)) {
                reviews.create(new ReviewRecord("no_veto_ask", REVIEWED, hash,
                        ReviewRecord.Kind.NO_VETO, ASK, ROUTE, ReviewRecord.Outcome.COMPLETE,
                        "owner", ReviewRecord.SignerRole.OWNER, "a".repeat(64)));
                reviews.create(new ReviewRecord("operational_ask", REVIEWED, hash,
                        ReviewRecord.Kind.OPERATIONAL_CAUSE, ASK,
                        OperationalCauses.subjectId(OperationalCauses.Category.PROVIDER_OUTAGE, ASK, "ask-0"),
                        ReviewRecord.Outcome.COMPLETE, "owner", ReviewRecord.SignerRole.OWNER,
                        "a".repeat(64)));
            }
            ledgers.put(hash, new FindingsLedger(root.resolve("safety"), root.resolve("disputes"),
                    root.resolve("reviews"), context));
            heads.put(hash, new FindingsLedger.ExternalHeads(
                    new FindingsLedger.ExternalHead(safety.headSha256().seq(), safety.headSha256().sha256()),
                    new FindingsLedger.ExternalHead(disputes.headSha256().seq(), disputes.headSha256().sha256()),
                    new FindingsLedger.ExternalHead(reviews.headSha256().seq(), reviews.headSha256().sha256())));
        }
        String nextArm = Stage1Receipt.read(setup.run().candidate().receipt()).arm();
        String freeArm = Stage1Receipt.read(setup.run().baselineMini().receipt()).arm();
        String paidArm = Stage1Receipt.read(setup.run().baseline41().receipt()).arm();
        RouteClassificationInputs.OwnerFacts owner = new RouteClassificationInputs.OwnerFacts(
                new KeyDefectWorkload.Parameters(BigDecimal.valueOf(30), BigDecimal.ONE,
                        BigDecimal.TEN, BigDecimal.valueOf(4)), Set.of(nextArm), Set.of(freeArm, paidArm), false);
        RouteClassificationInputs.RouteInput routed = RouteClassificationInputs.routeInput(ROUTE,
                report.routes().get(ROUTE), setup.run(), setup.frb(),
                new RouteClassificationInputs.RouteLedgers(ledgers, heads), owner,
                Map.of(), new RouteClassificationInputs.CostFacts(Set.of(), null));
        assertThat(routed.notes().composed()).isTrue();
        assertThat(routed.notes().compositionFailure()).isNull();
        RouteClassificationInputs.Built built = new RouteClassificationInputs.Built(
                Map.of(ROUTE, report.routes().get(ROUTE)), Map.of(ROUTE, routed.input()),
                Set.of(), Map.of(), Map.of(ROUTE, routed.notes()));
        FrbClassification classified = RouteClassificationInputs.classify(built).get(ROUTE);
        assertThat(classified.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(classified.causes()).contains("MISSING").doesNotContain("UNATTRIBUTED_INCONCLUSIVE",
                "LEDGER_NOT_SUPPLIED", "REVIEW_RECORD_MISSING");
    }
}
