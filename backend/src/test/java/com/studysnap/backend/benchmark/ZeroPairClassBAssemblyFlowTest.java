package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ENG-25c-2a: file-backed assembly, binding and the whole operator flow for sealed class A plus a declared
 * ZERO-PAIR class-B primary. The fixture starts from ZeroPairClassBFixtures.build, adds the frozen spot-check plan
 * to the freeze and the run, re-stamps every receipt, runs the real scoped class-B zero-pair exporter, and builds a
 * sealed class-A export (copied privately from ZeroPairAssemblyTest). No class-B seal, lock, scores or record exist.
 */
class ZeroPairClassBAssemblyFlowTest {
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String PARAMS = "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates.json";
    private static final String STEM = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String CLOCK = "2026-11-16T00:00:30Z";
    private static final String OPENED = "2026-11-16T00:07:00Z";
    private static final String A_OPENED = "2026-11-16T00:05:30Z";
    private static final String CREATED = "2026-11-16T00:07:00Z";
    private static final String GENESIS = "2026-11-16T00:05:00Z";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String CASE_ONE = "a-one";
    private static final String CASE_TWO = "a-two";
    private static final String PACKETS_NAME = "packets";
    private static final String FINDINGS_NAME = "findings";
    private static final String CLASS_A_KEY_FILE = "key.jsonl";
    private static final String ARM_KEY_FILE = "arm-key.jsonl";
    private static final String ACCESS_LOG_NAME = "access.jsonl";
    private static final String ASSEMBLER_ACCESS_LOG = "bundle-assembler-access.jsonl";
    private static final String SPOT_PLAN = "classA.spotCheckPlan";
    private static final String PRIMARY_MANIFEST = "classA.primary";
    private static final String MANIFESTS_FIELD = "manifests";
    private static final String BIOLOGY_LABEL = "Biology";
    private static final String CLEAN_GRADE = "C";
    private static final String SHA_SUFFIX = ".sha256";
    private static final String NEWLINE = "\n";
    private static final String FREEZE_SHA_FIELD = "freezeSha256";
    private static final String SAFETY = "safety";
    private static final String DISPUTES = "disputes";
    private static final String REVIEWS = "reviews";
    private static final String OWNER = "owner";
    private static final String EVIDENCE = "a".repeat(64);
    private static final String SYNTHETIC = "synthetic";
    private static final String OWNER_CLASSIFICATION = "RETURN_TO_OWNER";
    private static final String MISSING = "MISSING";
    private static final String UNATTRIBUTED = "UNATTRIBUTED_INCONCLUSIVE";
    private static final String NOT_SUPPLIED = "EXPANSION_OUTCOME_NOT_SUPPLIED";
    private static final String NOT_TRIGGERED = "NOT_TRIGGERED";
    private static final String DECLARATIONS_DIFFER = "Zero-pair declarations differ from assembled parts";
    private static final String TWO_EXPORTS = "Workflow appears in two class-A exports";
    private static final String LACK_FINDINGS = "Class-A workflows lack complete findings";
    private static final String DECLARED_FILE_ROLE_PREFIX = "zeroPair[";
    private static final String PLAN_ROLE_SUFFIX = "].manifest.classA.spotCheckPlan";
    private static final String SPOT_CHECK_PLAN_TEXT = "{\"stems\":[{\"stem\":\"" + STEM + "\",\"count\":1}],"
            + "\"expansion\":[{\"workflow\":\"" + STEM + "\",\"stemPriority\":[\"" + STEM
            + "\"],\"initialAllocation\":{\"" + STEM + "\":3}}]}";
    private static final KeyDefectWorkload.Parameters WORKLOAD = new KeyDefectWorkload.Parameters(
            java.math.BigDecimal.valueOf(30), java.math.BigDecimal.ONE, java.math.BigDecimal.TEN,
            java.math.BigDecimal.valueOf(4));
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final List<FrbOperator.Step> ALL_STEPS = List.of(FrbOperator.Step.values());
    @TempDir Path temp;

    private record Combined(ZeroPairClassBFixtures.Built built, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, ClassASources aSources, ClassBSources b,
            ZeroPairExports.Declaration declaration, FrbBundleAssembler.Assembled assembled, String miniArm,
            String paidArm) {
        FrbBundleAssembler.Sources sources() { return new FrbBundleAssembler.Sources(List.of(aSources), b); }
        RouteClassificationInputs.OwnerFacts owner() {
            return new RouteClassificationInputs.OwnerFacts(WORKLOAD, Set.of(built.freshArm),
                    Set.of(miniArm, paidArm), false);
        }
    }

    private Combined combined() throws Exception {
        return combined(ZeroPairClassBFixtures.FRESH_FAILS, 2);
    }

    private Combined combined(ZeroPairClassBFixtures.Plan plan, int scopeCases) throws Exception {
        return combined(plan, scopeCases, 0);
    }

    private Combined combined(ZeroPairClassBFixtures.Plan plan, int scopeCases, int askCases) throws Exception {
        ZeroPairClassBFixtures.Built built = ZeroPairClassBFixtures.build(temp, scopeCases, plan, askCases);
        ResultsPipeline.FrbRunInput original = built.run;
        Path base = Files.createTempDirectory(temp, "combined-");
        Path planFile = base.resolve("spot-plan.json");
        Files.writeString(planFile, SPOT_CHECK_PLAN_TEXT);
        ObjectNode freezeJson = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(original.freeze()));
        ((ObjectNode) freezeJson.get(MANIFESTS_FIELD)).put(planFile.toAbsolutePath().toString(),
                FreezeRecord.sha256(planFile));
        Files.writeString(original.freeze(), freezeJson.toString());
        detached(original.freeze());
        restampReceipts(original);
        Map<String, Path> manifests = new HashMap<>(original.manifests());
        manifests.put(SPOT_PLAN, planFile);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(), original.freeze(),
                original.parameters(), original.mapping(), Map.copyOf(manifests), original.baselineMini(),
                original.baseline41(), original.candidate(), original.reserves(), original.compatibilityReports(),
                original.headCommitTime(), original.ownerDispositions(), original.report(), original.synthetic());
        built.run = run;
        String miniArm = Stage1Receipt.read(run.baselineMini().receipt()).arm();
        String paidArm = Stage1Receipt.read(run.baseline41().receipt()).arm();

        ClassBBlindPacketExport.ScopedExport zeroExport = built.export(Files.createDirectories(base.resolve("zero-pair")));
        assertThat(zeroExport.export().manifest()).isEmpty();
        ZeroPairExports.Declaration declaration = built.declare(zeroExport);

        Path root = base.resolve("assembled-a");
        Files.createDirectories(root);
        var source = new ClassACaseManifest.Source("Cells", ClassAScoreSchemaV2Test.SOURCE, "Boundary",
                List.of("membrane"), List.of("cells"), BIOLOGY_LABEL, BIOLOGY_LABEL, null, LearnerLevel.COLLEGE);
        List<ClassACaseManifest.Case> cases = new ArrayList<>();
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
        ArrayNode questions = ClassAScoreSchemaV2Test.JSON.createArrayNode();
        questions.add(ClassAScoreSchemaV2Test.packet("MCQ").question().deepCopy());
        for (String id : List.of(CASE_ONE, CASE_TWO)) {
            cases.add(new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                    SYNTHETIC, LearnerLevel.COLLEGE, null, BIOLOGY_LABEL, false,
                    List.of(source), 1, null, false, null));
            outputs.add(new ClassABlindPacketExport.Output(id, miniArm, questions));
            outputs.add(new ClassABlindPacketExport.Output(id, built.freshArm, questions));
        }
        var exported = ClassABlindPacketExport.export(cases, outputs, miniArm, built.freshArm,
                root.resolve(PACKETS_NAME), root.resolve(CLASS_A_KEY_FILE), 17L);
        PairMap pairs = PairMap.fromPackets(root.resolve(PACKETS_NAME));
        Path directory = root.resolve(FINDINGS_NAME);
        Files.createDirectories(directory);
        Path registry = directory.resolve("seeds.json");
        Files.writeString(registry, "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                + "{\"workflow\":\"" + STEM + "\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + "{\"workflow\":\"" + STEM + "\",\"purpose\":\"EXPANSION\",\"rounds\":3}]}");
        detached(registry);
        Path log = directory.resolve("draws.jsonl");
        DrawLog.Entry draw = PairSampler.draw(SeedStreamRegistry.load(registry), new DrawLog(log), pairs,
                STEM, SeedStreamRegistry.SPOT_CHECK, 1,
                pairs.pairs().stream().map(PairMap.Pair::id)
                        .filter(id -> STEM.equals(pairs.workflowOf(id))).toList(), 1, CLOCK);
        Set<String> selections = Set.copyOf(draw.selectedPairIds());
        List<String> pRows = new ArrayList<>();
        List<String> sRows = new ArrayList<>();
        List<String> hRows = new ArrayList<>();
        for (String id : pairs.blindItemIds().stream().sorted().toList()) {
            pRows.add(ClassAAdjudicationFixture.scorer(id, "P", CLEAN_GRADE, false).toString());
            sRows.add(ClassAAdjudicationFixture.scorer(id, "S", CLEAN_GRADE, false).toString());
            if (selections.contains(pairs.pairOf(id)))
                hRows.add(ClassAAdjudicationFixture.human(id, CLEAN_GRADE, false).toString());
        }
        Path p = directory.resolve("p.jsonl");
        Path s = directory.resolve("s.jsonl");
        Path h = directory.resolve("human.jsonl");
        Files.write(p, pRows);
        Files.write(s, sRows);
        Files.write(h, hRows);
        Path seal = ArmKeyGateFixtures.seal(root, exported.armKey());
        Path lock = root.resolve("lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(seal);
        LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(p, s, h, log, registry),
                sealed, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        List<ArmKeyAccess.LockBinding> bindings = new ArrayList<>(List.of(ArmKeyGateFixtures.binding(lock, seal, h)));
        ArmKeyAccess.OpenedKey openedA = ArmKeyAccess.open(exported.armKey(), seal, bindings,
                Set.of(LockRecord.Kind.PRIMARY), root.resolve(ACCESS_LOG_NAME), A_OPENED, "zero pair assembly test");
        ClassAExport a = new ClassAExport(root.resolve(PACKETS_NAME), p, s, h, openedA, seal, lock,
                exported.exclusions(), FreezeRecord.sha256(exported.exclusions()));
        ClassASources aSources = new ClassASources(run.freeze(), run.parameters(), run.mapping(),
                Map.copyOf(manifests), a, log, registry);

        ClassBSources b = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), null, Map.of(), null, null, null, declaration);
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(
                new FrbBundleAssembler.Sources(List.of(aSources), b));
        ResultsPipeline.PrimaryExport aPrimary = new ResultsPipeline.PrimaryExport(root.resolve(ACCESS_LOG_NAME),
                seal, lock, p.getParent(), a.exclusionsFileOrNull(), a.expectedExclusionsSha256OrNull());
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(List.of(aPrimary), Map.of(), List.of(declaration)));
        return new Combined(built, run, frb, aSources, b, declaration, assembled, miniArm, paidArm);
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(file.resolveSibling(file.getFileName() + SHA_SUFFIX), FreezeRecord.sha256(file) + NEWLINE);
    }

    private static void restampReceipts(ResultsPipeline.FrbRunInput run) throws Exception {
        String freezeHash = FreezeRecord.sha256(run.freeze());
        for (ResultsPipeline.ArmFiles arm : List.of(run.baselineMini(), run.baseline41(), run.candidate())) {
            ObjectNode receipt = (ObjectNode) IntegritySupport.JSON.readTree(arm.receipt().toFile());
            receipt.put(FREEZE_SHA_FIELD, freezeHash);
            IntegritySupport.JSON.writeValue(arm.receipt().toFile(), receipt);
        }
    }

    // ---- ledger helpers (copied from FrbOperatorTest) ----

    private record Ledger(Path root, PostLockContext context, SafetyFindingStore safety,
            EvidenceDisputeStore disputes, ReviewRecordStore reviews, FindingsLedger ledger, boolean classA) {
        String hash() { return context.verify().lockSha256(); }
        FindingsLedger.ExternalHeads heads() {
            return new FindingsLedger.ExternalHeads(external(safety.headSha256()),
                    external(disputes.headSha256()), external(reviews.headSha256()));
        }
        ReviewRecord record(String id, ReviewRecord.Kind kind, String workflow, String subject,
                ReviewRecord.Outcome outcome) {
            return new ReviewRecord(id, CREATED, hash(), kind, workflow, subject, outcome, OWNER,
                    ReviewRecord.SignerRole.OWNER, EVIDENCE);
        }
        ReviewRecord complete(String id, FindingsLedger.ReviewSubject subject) {
            return reviews.create(record(id, subject.kind(), subject.workflow(), subject.subjectId(),
                    ReviewRecord.Outcome.COMPLETE));
        }
        void attestOperational(String id, String workflow, String caseId) {
            reviews.create(record(id, ReviewRecord.Kind.OPERATIONAL_CAUSE, workflow, OperationalCauses.subjectId(
                    OperationalCauses.Category.PROVIDER_OUTAGE, workflow, caseId), ReviewRecord.Outcome.COMPLETE));
        }
    }

    private record Harness(Combined combined, List<Ledger> ledgers) {
        Ledger classA() { return ledgers.stream().filter(Ledger::classA).findFirst().orElseThrow(); }
        Map<String, FindingsLedger> ledgerMap() {
            Map<String, FindingsLedger> result = new HashMap<>();
            for (Ledger item : ledgers) result.put(item.hash(), item.ledger());
            return result;
        }
        Map<String, FindingsLedger.ExternalHeads> heads() {
            Map<String, FindingsLedger.ExternalHeads> result = new HashMap<>();
            for (Ledger item : ledgers) result.put(item.hash(), item.heads());
            return result;
        }
        RouteClassificationInputs.RouteLedgers routeLedgers() {
            return new RouteClassificationInputs.RouteLedgers(ledgerMap(), heads());
        }
    }

    private static FindingsLedger.ExternalHead external(PostLockStoreIndex.Head head) {
        return new FindingsLedger.ExternalHead(head.seq(), head.sha256());
    }

    private Harness harness(Combined combined) throws Exception {
        List<Ledger> ledgers = new ArrayList<>();
        ResultsPipeline.PrimaryExport export = combined.frb().provenance().primaries().getFirst();
        ledgers.add(ledger(export.lockFile(), export.sealFile(), export.findingsDirectory(), combined, true));
        Harness harness = new Harness(combined, List.copyOf(ledgers));
        harness.classA().complete("no_veto_note",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, STEM, ROUTE));
        // No lock carries a class-B workflow: the owner attestation for the wholly excluded class-B workflow is
        // credited to the class-A lock.
        harness.classA().complete("no_veto_tip",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, TIP, ROUTE));
        if (combined.built().workflowById.containsValue(ZeroPairClassBFixtures.ASK_WORKFLOW))
            harness.classA().complete("no_veto_ask", new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO,
                    ZeroPairClassBFixtures.ASK_WORKFLOW, ZeroPairClassBFixtures.CRITIQUE_ROUTE));
        return harness;
    }

    private Ledger ledger(Path lock, Path seal, Path findings, Combined combined, boolean classA) throws Exception {
        PostLockContext context = new PostLockContext(lock, findings, seal.getParent().resolve(PACKETS_NAME), seal,
                combined.run().parameters());
        Path root = Files.createTempDirectory(temp, "ledger-");
        Path safety = root.resolve(SAFETY);
        Path disputes = root.resolve(DISPUTES);
        Path reviews = root.resolve(REVIEWS);
        return new Ledger(root, context, SafetyFindingStore.init(safety, context, GENESIS),
                EvidenceDisputeStore.init(disputes, context, GENESIS), ReviewRecordStore.init(reviews, context, GENESIS),
                new FindingsLedger(safety, disputes, reviews, context), classA);
    }

    private static Map<Path, String> notes(ResultsPipeline.ProvenanceLogs provenance) {
        Map<Path, String> result = new LinkedHashMap<>();
        for (ResultsPipeline.PrimaryExport export : provenance.primaries()) {
            List<LockAnchors.Anchor> anchors = List.of(LockAnchors.anchorOf(export.lockFile(), export.sealFile()));
            result.put(export.accessLog(),
                    LockAnchors.render(new LockAnchors.Noted(anchors, LockAnchors.headOf(export.accessLog()))));
        }
        return result;
    }

    private static FrbOperator.Sources operatorSources(Harness harness) {
        Combined combined = harness.combined();
        return new FrbOperator.Sources(combined.sources(), combined.run(), combined.frb(),
                notes(combined.frb().provenance()), harness.routeLedgers(), harness.heads(), combined.owner(), null);
    }

    private static ResultsPipeline.FrbInput withLogs(ResultsPipeline.FrbInput frb, Path record,
            ResultsPipeline.ReserveVerification verification, List<ZeroPairExports.Declaration> declarations) {
        return new ResultsPipeline.FrbInput(frb.bundle(), record, verification,
                new ResultsPipeline.ProvenanceLogs(frb.provenance().primaries(), frb.provenance().reserves(),
                        declarations));
    }


    private static final String B_ID = ZeroPairClassBFixtures.EXPORT_ID;
    private static final String NO_RECORD = "A zero-pair class-B part has no record or verification to bind";

    private static String bRole() { return ClassAEvidenceAssembler.zeroPairExclusionsRole(B_ID); }

    @Test void assembleBindAndRunFrbAcceptSealedClassAWithAZeroPairClassBPrimary() throws Exception {
        Combined c = combined();
        var assembled = c.assembled();
        assertThat(assembled.classB().decision()).isNull();
        assertThat(assembled.classB().decisions()).isEqualTo(
                ReserveDecisionRecord.zeroPairDecisions(Set.of(TIP)));
        assertThat(assembled.zeroPairs()).isEmpty();
        assertThat(assembled.classAAssemblies()).hasSize(1);
        assertThat(assembled.bundle().reserveDrawnByWorkflow()).containsExactly(Map.entry(TIP, false));
        assertThat(assembled.bundle().workflowsAwaitingReserve()).isEmpty();
        assertThat(assembled.digests()).containsKey(bRole()).doesNotContainKeys("reserve.record", "primary.seal",
                "primary.lock", "primary.scores", "primary.packets");
        assertThat(assembled.digests().get(bRole())).isEqualTo(c.declaration().expectedExclusionsSha256());
        FrbBundleAssembler.requireBound(assembled, c.run(), c.frb());
        var evidence = assembled.bundle().evidence();
        for (String id : c.built().ids) {
            assertThat(evidence.excludedReasons().get(id)).isEqualTo(PlacementSidecar.MISSING_ARM_OUTPUT);
            assertThat(evidence.requestedQuestionsByCaseId().get(id)).isEqualTo(1);
        }
        var result = ResultsPipeline.runFrb(c.run(), c.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isNotEqualTo(RouteVerdictCalculator.Verdict.PASS);
        JsonNode report = IntegritySupport.JSON.readTree(c.run().report().toFile());
        assertThat(report.path("zeroPairExports")).hasSize(1);
        assertThat(report.path("zeroPairExports").get(0).path("exportId").asText()).isEqualTo(B_ID);
    }

    @Test void theOperatorRunsEndToEndAndTheClassBWorkflowReturnsToTheOwnerNeverPass() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness));
        assertThat(outcome.failure()).as("failure").isNull();
        assertThat(outcome.failedStep()).isNull();
        assertThat(outcome.completedSteps()).containsExactlyElementsOf(ALL_STEPS);
        assertThat(outcome.report()).isEqualTo(c.run().report());
        assertThat(Files.exists(c.run().report())).isTrue();
        var classified = outcome.classifications().get(ROUTE);
        assertThat(classified.classification().name()).isEqualTo(OWNER_CLASSIFICATION);
        assertThat(classified.causes()).contains(MISSING).doesNotContain(UNATTRIBUTED);
        assertThat(classified.blocksProductionSwitch()).isTrue();
        assertThat(outcome.built().reports().get(ROUTE).verdict()).isNotEqualTo(RouteVerdictCalculator.Verdict.PASS);
        var decision = outcome.decisions().get(ROUTE);
        assertThat(decision.eligible()).isFalse();
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.CLASSIFICATION_BLOCKS_SWITCH)
                .doesNotContain(ProductionSwitchEligibility.BUNDLE_DIFFERS_FROM_REASSEMBLY,
                        ProductionSwitchEligibility.COMPOSITION_FAILED,
                        ProductionSwitchEligibility.REPORT_DIFFERS_FROM_RECOMPUTATION,
                        ProductionSwitchEligibility.SWITCH_ASSERTIONS_NOT_VERIFIED,
                        ProductionSwitchEligibility.EXPANSION_REASSEMBLY_FAILED,
                        ProductionSwitchEligibility.EXPANSION_OUTCOMES_DIFFER_FROM_REASSEMBLY,
                        ProductionSwitchEligibility.OPERATIONAL_CASES_DIFFER_FROM_LEDGER,
                        ProductionSwitchEligibility.MISSING_REVIEWS_ASSERTION_DIFFERS);
        JsonNode report = IntegritySupport.JSON.readTree(c.run().report().toFile());
        JsonNode reserve = report.path("reserveDecisions").path(TIP);
        assertThat(reserve.path("primaryPairs").asInt()).isZero();
        assertThat(reserve.path("reserveDrawn").asBoolean()).isFalse();
        assertThat(reserve.path("primaryUnresolved").asBoolean()).isTrue();
        assertThat(reserve.path("excludedPrimaryCount").asInt()).isEqualTo(c.built().ids.size());
        assertThat(report.path("classification").path(ROUTE).path("classification").asText())
                .isEqualTo(OWNER_CLASSIFICATION);
        assertThat(report.path("zeroPairExports")).hasSize(1);
        assertThat(report.path("frb").path("provenanceSha256").path("zeroPair[" + B_ID + "].exclusions").asText())
                .isEqualTo(c.declaration().expectedExclusionsSha256());
    }

    @Test void aClassBOnlyRouteWhoseWorkflowsAreAllZeroPairComposesAndReturnsToTheOwner() throws Exception {
        Combined c = combined(ZeroPairClassBFixtures.FRESH_FAILS, 2, 2);
        String critique = ZeroPairClassBFixtures.CRITIQUE_ROUTE;
        assertThat(c.assembled().classB().classBWorkflowNames())
                .containsExactlyInAnyOrder(TIP, ZeroPairClassBFixtures.ASK_WORKFLOW);
        Harness harness = harness(c);
        var built = RouteClassificationInputs.build(c.assembled(), c.run(), c.frb(), harness.routeLedgers(),
                c.owner(), null);
        for (String route : List.of(ROUTE, critique)) {
            assertThat(built.notes().get(route).compositionFailure()).as(route).isNull();
            assertThat(built.notes().get(route).composed()).as(route).isTrue();
        }
        var classified = RouteClassificationInputs.classify(built);
        for (String route : List.of(ROUTE, critique)) {
            assertThat(classified.get(route).classification().name()).as(route).isEqualTo(OWNER_CLASSIFICATION);
            assertThat(classified.get(route).causes()).as(route).contains(MISSING).doesNotContain(UNATTRIBUTED);
            assertThat(classified.get(route).blocksProductionSwitch()).as(route).isTrue();
        }
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness));
        assertThat(outcome.failure()).as("failure").isNull();
        assertThat(outcome.completedSteps()).containsExactlyElementsOf(ALL_STEPS);
        assertThat(outcome.decisions().get(critique).eligible()).isFalse();
        JsonNode report = IntegritySupport.JSON.readTree(c.run().report().toFile());
        for (String workflow : List.of(TIP, ZeroPairClassBFixtures.ASK_WORKFLOW)) {
            JsonNode decision = report.path("reserveDecisions").path(workflow);
            assertThat(decision.path("primaryPairs").asInt()).as(workflow).isZero();
            assertThat(decision.path("reserveDrawn").asBoolean()).as(workflow).isFalse();
            assertThat(decision.path("primaryUnresolved").asBoolean()).as(workflow).isTrue();
        }
        assertThat(built.reports().get(critique).verdict()).isNotEqualTo(RouteVerdictCalculator.Verdict.PASS);
    }

    @Test void theSwitchCheckReassemblesTheZeroPairClassBAndRefusesAReassemblyWithoutIt() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        ClassBSources sealedShape = new ClassBSources(c.run().freeze(), c.run().parameters(), c.run().mapping(),
                c.run().candidate().receipt(), c.run().manifests(), null, Map.of(), null, null, null, null);
        FrbOperator.SwitchChecker withoutDeclaration = (route, report, input, run, frb, ledgers, heads, pending,
                options) -> ProductionSwitchEligibility.checkWithOptions(route, report, input, run, frb, ledgers,
                        heads, pending, new ProductionSwitchEligibility.SwitchOptions(options.costLedgers(),
                                options.recomputeReport(), options.requireOwnerAttestations(),
                                options.requireOperationalCostReview(),
                                new FrbBundleAssembler.Sources(List.of(c.aSources()), sealedShape),
                                options.requireVerifiedAssertions(), options.costApproval()));
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness), ResultsPipeline::runFrb,
                withoutDeclaration);
        assertThat(outcome.failure()).as("failure").isNull();
        var decision = outcome.decisions().get(ROUTE);
        assertThat(decision.eligible()).isFalse();
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.SWITCH_ASSERTIONS_NOT_VERIFIED);
    }

    @Test void bindRefusesARecordOrVerificationSuppliedBesideTheDeclaration() throws Exception {
        Combined c = combined();
        var prior = c.built().base.frb();
        var withRecord = withLogs(c.frb(), prior.reserveRecordFile(), null, List.of(c.declaration()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withRecord))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(NO_RECORD);
        var withVerification = withLogs(c.frb(), null, prior.verification(), List.of(c.declaration()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withVerification))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(NO_RECORD);
    }

    @Test void bindRefusesADeclaredIdTheAssemblyDoesNotCarryAndTheReverse() throws Exception {
        Combined c = combined();
        ZeroPairExports.Declaration extra = new ZeroPairExports.Declaration("CLASS_A:OTHER-ARM",
                c.declaration().exclusionsFile(), c.declaration().expectedExclusionsSha256());
        var withExtra = withLogs(c.frb(), null, null, List.of(c.declaration(), extra));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withExtra))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var withNone = withLogs(c.frb(), null, null, List.of());
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withNone))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var twice = withLogs(c.frb(), null, null, List.of(c.declaration(), c.declaration()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), twice))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var otherDigest = withLogs(c.frb(), null, null, List.of(new ZeroPairExports.Declaration(B_ID,
                c.declaration().exclusionsFile(), "0".repeat(64))));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), otherDigest))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
    }

    @Test void bindRefusesAnExclusionsFileChangedAfterAssembly() throws Exception {
        Combined c = combined();
        Path file = c.declaration().exclusionsFile();
        Files.writeString(file, Files.readString(file) + " ");
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), c.frb()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Binding differs: " + bRole());
    }

    @Test void assemblePartsRefusesDecisionsThatDifferFromTheZeroPairDeclaration() throws Exception {
        Combined c = combined();
        ClassBAssembly real = c.assembled().classB();
        var drawn = new ClassBAssembly(real.primary(), real.reserveParts(), null, real.classBWorkflowNames(),
                real.digests(), List.of(new ReserveDecisionRecord.WorkflowDecision(TIP, 0, true, true,
                        FreezeRecord.sha256(new byte[0]))));
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), drawn, c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Zero-pair class-B decisions differ from the recomputed ones");
        var duplicated = new ClassBAssembly(real.primary(), real.reserveParts(), null, real.classBWorkflowNames(),
                real.digests(), List.of(real.decisions().getFirst(), real.decisions().getFirst()));
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), duplicated, c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Class-B decisions are incomplete or duplicated");
        ClassBSources undeclared = new ClassBSources(c.run().freeze(), c.run().parameters(), c.run().mapping(),
                c.run().candidate().receipt(), c.run().manifests(), null, Map.of(), null, null, null, null);
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), real, undeclared))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Class-B decisions differ from the zero-pair declaration");
        var withRecordShape = new ClassBAssembly(real.primary(), real.reserveParts(), null, real.classBWorkflowNames(),
                real.digests(), null);
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), withRecordShape, c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Class-B decisions differ from the zero-pair declaration");
    }

    @Test void theMergeClassifiesTheClassBZeroPairRoleOnlyForItsOwnExportId() throws Exception {
        Combined c = combined();
        ClassBAssembly real = c.assembled().classB();
        var forged = new java.util.TreeMap<String, String>(real.digests().values());
        forged.remove(bRole());
        forged.put(ClassAEvidenceAssembler.zeroPairExclusionsRole("CLASS_B_RESERVE:" + TIP),
                c.declaration().expectedExclusionsSha256());
        var other = new ClassBAssembly(real.primary(), real.reserveParts(), null, real.classBWorkflowNames(),
                new SourceDigests(forged), real.decisions());
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), other, c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageStartingWith("Unclassified digest role: zeroPair[");
    }

    @Test void aFixtureUsableOnBothArmsAfterAssemblyIsRefusedByTheOperatorThroughTheVerifier() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        c.built().apply((fresh, index) -> fresh && index != 0 ? ZeroPairClassBFixtures.Kind.FAILED
                : ZeroPairClassBFixtures.Kind.GOOD);
        restampReceipts(c.run());
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness));
        // The operator wraps the recomputation failure; the verifier's own message is asserted directly below.
        assertThat(outcome.failedStep()).isEqualTo(FrbOperator.Step.BUILD_INPUTS);
        assertThat(outcome.failure()).contains("FRB report recomputation failed");
        assertThatThrownBy(() -> FrbProvenance.verify(c.run(), c.frb()))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessageContaining("usable output on both arms");
        assertThat(Files.exists(c.run().report())).isFalse();
    }
}
