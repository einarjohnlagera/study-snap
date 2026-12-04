package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cost approval eligibility on the clean 5r-2a combined fixture. Setup, receipt restamping,
 * ledgers, harness, cost ledger, and anchor-note helpers are private copies from
 * SwitchTimeAssertionsTest, whose setup came from RouteClassificationInputsTest and
 * FrbOperatorTest. The operator uses the real FRB runner and a recording switch checker.
 */
class CostApprovalEligibleTest {
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String STEM = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String CLOCK = "2026-11-16T00:00:30Z";
    private static final String OPENED = "2026-11-16T00:07:00Z";
    private static final String A_OPENED = "2026-11-16T00:05:30Z";
    private static final String CREATED = OPENED;
    private static final String LATER = "2026-11-16T00:08:00Z";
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
    private static final String JSON_SUFFIX = ".json";
    private static final String TEMP_ROOT = "java.io.tmpdir";
    private static final String COST_CAPS = "{\"schema\":1,\"caps\":{\"STAGE_1\":\"1\"}}";
    private static final String SYNTHETIC = "synthetic";
    private static final String WORKFLOW_JSON_PREFIX = "{\"workflow\":\"";
    private static final String ONE_DOLLAR = "1.00";
    private static final KeyDefectWorkload.Parameters WORKLOAD = new KeyDefectWorkload.Parameters(
            BigDecimal.valueOf(30), BigDecimal.ONE, BigDecimal.TEN, BigDecimal.valueOf(4));
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final RouteClassificationInputs.OwnerFacts OWNER_FACTS = new RouteClassificationInputs.OwnerFacts(
            WORKLOAD, Set.of(LUNA), Set.of(MINI, PAID), false);
    @TempDir Path temp;

    // ---- Copied from RouteClassificationInputsTest.setup (the 5r-2a combined fixture) ----

    private record Setup(FrbBundleAssembler.Assembled assembled, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, ClassASources aSources, ClassBSources b, Path aRoot) {
        FrbBundleAssembler.Sources bundleSources() { return new FrbBundleAssembler.Sources(List.of(aSources), b); }
        ResultsPipeline.PrimaryExport aPrimary() { return frb.provenance().primaries().getFirst(); }
        ResultsPipeline.PrimaryExport bPrimary() { return frb.provenance().primaries().getLast(); }
        ResultsPipeline.ReserveExport reserve() { return frb.provenance().reserves().get(TIP); }
    }

    private Setup setup(boolean withReserve) throws Exception {
        return setup(withReserve, false);
    }

    private Setup setup(boolean withReserve, boolean expensiveCandidate) throws Exception {
        Path base = Files.createTempDirectory(temp, "fixture-");
        FrbPipelineTest pipeline = new FrbPipelineTest();
        pipeline.temp = base;
        FrbPipelineTest.Fixture pipelineFixture = pipeline.fixture(withReserve, 0, 2, false);
        ResultsPipeline.FrbRunInput run = pipelineFixture.run();
        Path plan = base.resolve("spot-plan.json");
        Files.writeString(plan, "{\"stems\":[{\"stem\":\"" + STEM + "\",\"count\":1}],\"expansion\":[{\"workflow\":\""
                + STEM + "\",\"stemPriority\":[\"" + STEM + "\"],\"initialAllocation\":{\"" + STEM + "\":3}}]}");
        ObjectNode freeze = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(run.freeze()));
        ((ObjectNode) freeze.get(MANIFESTS_FIELD)).put(plan.toAbsolutePath().toString(), FreezeRecord.sha256(plan));
        Files.writeString(run.freeze(), freeze.toString());
        detached(run.freeze());
        restampReceipts(run, expensiveCandidate);
        Map<String, Path> manifests = new HashMap<>(run.manifests());
        manifests.put(SPOT_PLAN, plan);
        Path root = base.resolve("assembled-a");
        Files.createDirectories(root);
        var source = new ClassACaseManifest.Source("Cells", ClassAScoreSchemaV2Test.SOURCE, "Boundary",
                List.of("membrane"), List.of("cells"), BIOLOGY_LABEL, BIOLOGY_LABEL, null, LearnerLevel.COLLEGE);
        List<ClassACaseManifest.Case> cases = new ArrayList<>();
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
        ArrayNode questions = ClassAScoreSchemaV2Test.JSON.createArrayNode();
        for (int i = 0; i < 2; i++) questions.add(ClassAScoreSchemaV2Test.packet("MCQ").question().deepCopy());
        for (String id : List.of(CASE_ONE, CASE_TWO)) {
            cases.add(new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                    SYNTHETIC, LearnerLevel.COLLEGE, null, BIOLOGY_LABEL, false,
                    List.of(source), 2, null, false, null));
            outputs.add(new ClassABlindPacketExport.Output(id, MINI, questions));
            outputs.add(new ClassABlindPacketExport.Output(id, LUNA, questions));
        }
        var exported = ClassABlindPacketExport.export(cases, outputs, MINI, LUNA,
                root.resolve(PACKETS_NAME), root.resolve(CLASS_A_KEY_FILE), 17L);
        PairMap pairs = PairMap.fromPackets(root.resolve(PACKETS_NAME));
        Path directory = root.resolve(FINDINGS_NAME);
        Files.createDirectories(directory);
        Path registry = directory.resolve("seeds.json");
        Files.writeString(registry, "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                + WORKFLOW_JSON_PREFIX + STEM + "\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + WORKFLOW_JSON_PREFIX + STEM + "\",\"purpose\":\"EXPANSION\",\"rounds\":3}]}");
        detached(registry);
        Path log = directory.resolve("draws.jsonl");
        DrawLog.Entry draw = PairSampler.draw(SeedStreamRegistry.load(registry), new DrawLog(log), pairs,
                STEM, SeedStreamRegistry.SPOT_CHECK, 1,
                pairs.pairs().stream().map(PairMap.Pair::id)
                        .filter(id -> STEM.equals(pairs.workflowOf(id))).toList(), 1, CLOCK);
        Set<String> selections = Set.copyOf(draw.selectedPairIds());
        List<String> pRows = new ArrayList<>(), sRows = new ArrayList<>(), hRows = new ArrayList<>();
        for (String id : pairs.blindItemIds().stream().sorted().toList()) {
            pRows.add(ClassAAdjudicationFixture.scorer(id, "P", CLEAN_GRADE, false).toString());
            sRows.add(ClassAAdjudicationFixture.scorer(id, "S", CLEAN_GRADE, false).toString());
            if (selections.contains(pairs.pairOf(id)))
                hRows.add(ClassAAdjudicationFixture.human(id, CLEAN_GRADE, false).toString());
        }
        Path p = directory.resolve("p.jsonl"), s = directory.resolve("s.jsonl"), h = directory.resolve("human.jsonl");
        Files.write(p, pRows); Files.write(s, sRows); Files.write(h, hRows);
        Path seal = ArmKeyGateFixtures.seal(root, exported.armKey());
        Path lock = root.resolve("lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(seal);
        LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(p, s, h, log, registry),
                sealed, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        List<ArmKeyAccess.LockBinding> bindings = new ArrayList<>(List.of(ArmKeyGateFixtures.binding(lock, seal, h)));
        Set<LockRecord.Kind> kinds = Set.of(LockRecord.Kind.PRIMARY);
        if (withReserve) {
            ResultsPipeline.ReserveExport reserve = pipelineFixture.frb().provenance().reserves().get(TIP);
            bindings.add(new ArmKeyAccess.LockBinding(reserve.lockForPrimaryOpening(), reserve.sealFile(),
                    reserve.findingsDirectory()));
            kinds = Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE);
        }
        ArmKeyAccess.OpenedKey openedA = ArmKeyAccess.open(exported.armKey(), seal, bindings, kinds,
                root.resolve(ACCESS_LOG_NAME), A_OPENED, "route inputs test");
        ClassAExport a = new ClassAExport(root.resolve(PACKETS_NAME), p, s, h, openedA, seal, lock,
                exported.exclusions(), FreezeRecord.sha256(exported.exclusions()));
        ClassASources aSources = new ClassASources(run.freeze(), run.parameters(), run.mapping(),
                Map.copyOf(manifests), a, log, registry);

        ResultsPipeline.FrbInput original = pipelineFixture.frb();
        ResultsPipeline.ReserveVerification verification = original.verification();
        Path primaryRoot = verification.sealFile().getParent();
        ArmKeyAccess.OpenedKey primaryOpened = ArmKeyAccess.open(primaryRoot.resolve(ARM_KEY_FILE),
                verification.sealFile(), List.of(ArmKeyGateFixtures.binding(verification.primaryLockFile(),
                        verification.sealFile(), verification.scoresFile())), Set.of(LockRecord.Kind.PRIMARY),
                primaryRoot.resolve(ASSEMBLER_ACCESS_LOG), OPENED, "route inputs test primary");
        ClassBExport primary = new ClassBExport(verification.packetDirectory(), verification.scoresFile(),
                SCORERS, primaryOpened);
        Map<String, ClassBExport> reserves = new HashMap<>();
        Map<String, ResultsPipeline.ReserveExport> reserveLogs = new HashMap<>();
        if (withReserve) {
            ResultsPipeline.ReserveExport reserve = original.provenance().reserves().get(TIP);
            Path reserveRoot = reserve.sealFile().getParent();
            Path scores = reserveRoot.resolve("findings/scores.jsonl");
            ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(reserveRoot.resolve(ARM_KEY_FILE), reserve.sealFile(),
                    List.of(ArmKeyGateFixtures.binding(reserve.lockForReserveOpening(), reserve.sealFile(), scores)),
                    Set.of(LockRecord.Kind.PRIMARY), reserveRoot.resolve(ASSEMBLER_ACCESS_LOG),
                    OPENED, "route inputs test reserve");
            reserves.put(TIP, new ClassBExport(reserveRoot.resolve(PACKETS_NAME), scores, SCORERS, opened));
            reserveLogs.put(TIP, new ResultsPipeline.ReserveExport(TIP, reserve.reserveKeyAccessLog(),
                    reserve.sealFile(), reserve.lockForPrimaryOpening(), reserve.lockForReserveOpening(),
                    reserve.findingsDirectory(), reserveRoot.resolve(PACKETS_NAME), scores, SCORERS));
        }
        ClassBSources b = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), primary, reserves, original.reserveRecordFile(),
                verification.sealFile(), verification.primaryLockFile());
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(
                new FrbBundleAssembler.Sources(List.of(aSources), b));
        ResultsPipeline.PrimaryExport aPrimary = new ResultsPipeline.PrimaryExport(root.resolve(ACCESS_LOG_NAME),
                seal, lock, p.getParent(), a.exclusionsFileOrNull(), a.expectedExclusionsSha256OrNull());
        ResultsPipeline.PrimaryExport bPrimary = original.provenance().primaries().getLast();
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), original.reserveRecordFile(),
                verification, new ResultsPipeline.ProvenanceLogs(List.of(aPrimary, bPrimary), reserveLogs));
        return new Setup(assembled, run, frb, aSources, b, root);
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(file.resolveSibling(file.getFileName() + SHA_SUFFIX), FreezeRecord.sha256(file) + NEWLINE);
    }

    private static void restampReceipts(ResultsPipeline.FrbRunInput run, boolean expensiveCandidate) throws Exception {
        String newFreezeHash = FreezeRecord.sha256(run.freeze());
        List<ResultsPipeline.ArmFiles> arms = new ArrayList<>(List.of(run.baselineMini(), run.baseline41(),
                run.candidate()));
        run.reserves().values().forEach(reserve -> {
            arms.add(reserve.baseline());
            arms.add(reserve.candidate());
        });
        for (ResultsPipeline.ArmFiles arm : arms) {
            ObjectNode receipt = (ObjectNode) IntegritySupport.JSON.readTree(arm.receipt().toFile());
            receipt.put(FREEZE_SHA_FIELD, newFreezeHash);
            if (expensiveCandidate && arm == run.candidate())
                for (JsonNode row : receipt.get("cases"))
                    ((ObjectNode) row).put("conservativeUsd", new BigDecimal(ONE_DOLLAR))
                            .put("billedUsd", new BigDecimal(ONE_DOLLAR));
            IntegritySupport.JSON.writeValue(arm.receipt().toFile(), receipt);
        }
    }

    // ---- Ledger helpers copied from RouteClassificationInputsTest ----

    private record Ledger(Path root, PostLockContext context, SafetyFindingStore safety,
            EvidenceDisputeStore disputes, ReviewRecordStore reviews, FindingsLedger ledger, boolean classA) {
        String hash() { return context.verify().lockSha256(); }
        FindingsLedger.ExternalHeads heads() {
            return new FindingsLedger.ExternalHeads(external(safety.headSha256()),
                    external(disputes.headSha256()), external(reviews.headSha256()));
        }
        ReviewRecord complete(String id, FindingsLedger.ReviewSubject subject) {
            return reviews.create(new ReviewRecord(id, CREATED, hash(), subject.kind(), subject.workflow(),
                    subject.subjectId(), ReviewRecord.Outcome.COMPLETE, OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        }
        Path reviewFile(String id) { return root.resolve(REVIEWS).resolve(id + JSON_SUFFIX); }
    }

    private record Harness(Setup setup, List<Ledger> ledgers) {
        Ledger classA() { return ledgers.stream().filter(Ledger::classA).findFirst().orElseThrow(); }
        Ledger classB() { return ledgers.stream().filter(item -> !item.classA()).findFirst().orElseThrow(); }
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
        void attest() {
            classA().complete("no_veto_note", new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, STEM, ROUTE));
            classB().complete("no_veto_tip", new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, TIP, ROUTE));
        }
        ResultsPipeline.FrbRunInput run() { return setup.run(); }
    }

    private static FindingsLedger.ExternalHead external(PostLockStoreIndex.Head head) {
        return new FindingsLedger.ExternalHead(head.seq(), head.sha256());
    }

    private Harness harness(boolean withReserve) throws Exception {
        return harness(setup(withReserve), true);
    }

    private Harness harness(Setup setup, boolean attest) throws Exception {
        List<Ledger> ledgers = new ArrayList<>();
        List<ResultsPipeline.PrimaryExport> primaries = setup.frb().provenance().primaries();
        for (ResultsPipeline.PrimaryExport export : primaries)
            ledgers.add(ledger(export.lockFile(), export.sealFile(), export.findingsDirectory(), setup,
                    export == primaries.getFirst()));
        for (ResultsPipeline.ReserveExport export : setup.frb().provenance().reserves().values()) {
            ledgers.add(ledger(export.lockForPrimaryOpening(), export.sealFile(), export.findingsDirectory(), setup, false));
            ledgers.add(ledger(export.lockForReserveOpening(), export.sealFile(), export.findingsDirectory(), setup, false));
        }
        Harness h = new Harness(setup, List.copyOf(ledgers));
        h.classB().complete("class_b_complete",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.CLASS_B_WORKFLOW, TIP, TIP));
        if (attest) h.attest();
        return h;
    }

    private Ledger ledger(Path lock, Path seal, Path findings, Setup setup, boolean classA) throws Exception {
        PostLockContext context = new PostLockContext(lock, findings, seal.getParent().resolve(PACKETS_NAME), seal,
                setup.run().parameters());
        Path root = Files.createTempDirectory(temp, "ledger-");
        Path safety = root.resolve(SAFETY), disputes = root.resolve(DISPUTES), reviews = root.resolve(REVIEWS);
        return new Ledger(root, context, SafetyFindingStore.init(safety, context, GENESIS),
                EvidenceDisputeStore.init(disputes, context, GENESIS), ReviewRecordStore.init(reviews, context, GENESIS),
                new FindingsLedger(safety, disputes, reviews, context), classA);
    }

    private List<ProductionSwitchEligibility.CostLedgerInput> costLedgers() throws Exception {
        Path ledger = Files.createTempFile(temp, "cost-", ".jsonl");
        Files.delete(ledger);
        try (StageCapLedger ignored = StageCapLedger.open(ledger, Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE), true)) {
            // synthetic empty ledger
        }
        Path file = Files.createTempFile(temp, "approved-", JSON_SUFFIX);
        Files.writeString(file, COST_CAPS);
        return List.of(new ProductionSwitchEligibility.CostLedgerInput(ledger, ApprovedCaps.load(file)));
    }

    // ---- Operator helpers ----

    /** The expected anchors per access log, from the provenance and the files on disk (fact 2). */
    private static Map<Path, List<LockAnchors.Anchor>> expectedAnchors(ResultsPipeline.ProvenanceLogs provenance) {
        Map<Path, List<LockAnchors.Anchor>> result = new LinkedHashMap<>();
        for (ResultsPipeline.PrimaryExport export : provenance.primaries()) {
            List<LockAnchors.Anchor> anchors = new ArrayList<>();
            anchors.add(LockAnchors.anchorOf(export.lockFile(), export.sealFile()));
            for (ResultsPipeline.ReserveExport reserve : provenance.reserves().values())
                anchors.add(LockAnchors.anchorOf(reserve.lockForPrimaryOpening(), reserve.sealFile()));
            result.put(export.accessLog(), anchors);
        }
        for (ResultsPipeline.ReserveExport reserve : provenance.reserves().values())
            result.put(reserve.reserveKeyAccessLog(),
                    List.of(LockAnchors.anchorOf(reserve.lockForReserveOpening(), reserve.sealFile())));
        return result;
    }

    private static String note(List<LockAnchors.Anchor> anchors, Path logFile) {
        return LockAnchors.render(new LockAnchors.Noted(anchors, LockAnchors.headOf(logFile)));
    }

    private static Map<Path, String> notes(ResultsPipeline.ProvenanceLogs provenance) {
        Map<Path, String> result = new LinkedHashMap<>();
        expectedAnchors(provenance).forEach((logFile, anchors) -> result.put(logFile, note(anchors, logFile)));
        return result;
    }

    private static final String COST_REPORT_NAME = "owner-cost-review.json";
    private static final String APPROVAL_PREFIX = "approved-";
    private static final String STALE_SUBJECT = "ca-" + "f".repeat(32);
    private static final String BAD_DIGEST = "b".repeat(64);
    private static final String TRIGGERED_FLAG = CostApprovals.TRIGGERED_PREFIX + STEM;

    private record Call(String route, RouteVerdictCalculator.RouteReport report, FrbClassificationInput input,
            ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb,
            Map<String, FindingsLedger> ledgers, Map<String, FindingsLedger.ExternalHeads> fresh,
            Set<String> pending, ProductionSwitchEligibility.SwitchOptions options) {
        ProductionSwitchEligibility.Decision check(ProductionSwitchEligibility.SwitchOptions chosen) {
            return ProductionSwitchEligibility.checkWithOptions(route, report, input, run, frb, ledgers,
                    fresh, pending, chosen);
        }
        ProductionSwitchEligibility.SwitchOptions options(boolean assertions,
                ProductionSwitchEligibility.CostApprovalInput approval) {
            return new ProductionSwitchEligibility.SwitchOptions(options.costLedgers(), true, true, true,
                    options.reassemblySources(), assertions, approval);
        }
    }

    private record Scenario(Harness harness, FrbOperator.Outcome outcome, Call call,
            ProductionSwitchEligibility.CostApprovalInput approval,
            Map<String, OperationalCostReview.Result> review) {
        ProductionSwitchEligibility.Decision decision() { return outcome.decisions().get(ROUTE); }
    }

    private enum ApprovalMode { ALL, NONE, OTHER_WORKFLOW, STALE_SUBJECT, LATE }

    private Scenario scenario(boolean expensive, ApprovalMode mode, boolean changeFigure) throws Exception {
        Setup setup = setup(false, expensive);
        Map<String, OperationalCostReview.Result> review = ResultsPipeline.operationalCostReview(setup.run());
        List<String> workflows = FrozenGateParameters.load(setup.run().parameters()).routes.get(ROUTE).workflows();
        if (expensive) {
            assertThat(workflows.stream().anyMatch(wf ->
                    review.get(wf).status() == OperationalCostReview.Status.TRIGGERED)).isTrue();
            assertThat(workflows.stream().map(review::get).map(OperationalCostReview.Result::status))
                    .doesNotContain(OperationalCostReview.Status.UNDETERMINED);
        } else assertThat(workflows.stream().map(review::get).map(OperationalCostReview.Result::status))
                .containsOnly(OperationalCostReview.Status.OK);
        Harness h = harness(setup, true);
        List<ProductionSwitchEligibility.CostLedgerInput> costs = costLedgers();
        ProductionSwitchEligibility.CostApprovalInput approval = null;
        if (expensive) {
            CostReport.Rendered rendered = CostReport.render(h.run(), costs, null);
            Path report = Files.createTempDirectory(temp, "cost-report-").resolve(COST_REPORT_NAME);
            CostReport.writeNew(report, rendered);
            EvidenceMapping mapping = EvidenceMapping.load(h.run().mapping());
            FreezeRecord freeze = FreezeRecord.load(h.run().freeze());
            List<String> triggered = workflows.stream().filter(wf ->
                    review.get(wf).status() == OperationalCostReview.Status.TRIGGERED).toList();
            assertThat(triggered).isNotEmpty();
            if (mode == ApprovalMode.OTHER_WORKFLOW) assertThat(triggered).hasSizeGreaterThan(1);
            for (String wf : triggered) {
                if (mode == ApprovalMode.NONE || mode == ApprovalMode.LATE) continue;
                if (mode == ApprovalMode.OTHER_WORKFLOW && wf.equals(triggered.getFirst())) continue;
                Ledger ledger = wf.equals(STEM) ? h.classA() : h.classB();
                String subject = mode == ApprovalMode.STALE_SUBJECT ? STALE_SUBJECT
                        : CostApprovals.subjectId(wf, review.get(wf), mapping.costFigure,
                                OperationalCostReview.usesPaidBaseline(freeze, wf), rendered.sha256());
                ledger.reviews().create(new ReviewRecord(APPROVAL_PREFIX + wf.toLowerCase(java.util.Locale.ROOT), CREATED, ledger.hash(),
                        ReviewRecord.Kind.COST_APPROVAL, wf, subject, ReviewRecord.Outcome.COMPLETE,
                        OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
            }
            if (changeFigure) {
                ObjectNode receipt = (ObjectNode) IntegritySupport.JSON.readTree(h.run().candidate().receipt().toFile());
                for (JsonNode row : receipt.get("cases"))
                    ((ObjectNode) row).put("conservativeUsd", new BigDecimal("2.00"))
                            .put("billedUsd", new BigDecimal("2.00"));
                IntegritySupport.JSON.writeValue(h.run().candidate().receipt().toFile(), receipt);
                CostReport.Rendered newer = CostReport.render(h.run(), costs, null);
                Path newerPath = Files.createTempDirectory(temp, "cost-report-new-").resolve(COST_REPORT_NAME);
                CostReport.writeNew(newerPath, newer);
                assertThat(newer.sha256()).isNotEqualTo(rendered.sha256());
                approval = new ProductionSwitchEligibility.CostApprovalInput(newerPath, newer.sha256());
            } else approval = new ProductionSwitchEligibility.CostApprovalInput(report, rendered.sha256());
        }
        Map<String, FindingsLedger.ExternalHeads> heads = h.heads();
        FrbOperator.Sources source = new FrbOperator.Sources(setup.bundleSources(), h.run(), setup.frb(),
                notes(setup.frb().provenance()), h.routeLedgers(), heads, OWNER_FACTS, costs, approval);
        List<Call> calls = new ArrayList<>();
        FrbOperator.SwitchChecker recording = (route, routeReport, input, run, frb, ledgers, fresh,
                pending, options) -> {
            calls.add(new Call(route, routeReport, input, run, frb, ledgers, fresh, pending, options));
            return ProductionSwitchEligibility.checkWithOptions(route, routeReport, input, run, frb,
                    ledgers, fresh, pending, options);
        };
        FrbOperator.Outcome outcome = FrbOperator.run(source, ResultsPipeline::runFrb, recording);
        assertThat(outcome.failedStep()).isNull();
        assertThat(outcome.failure()).isNull();
        assertThat(outcome.completedSteps()).containsExactly(FrbOperator.Step.values());
        assertThat(calls).hasSize(1);
        return new Scenario(h, outcome, calls.getFirst(), approval, review);
    }

    private static void reasons(ProductionSwitchEligibility.Decision decision, String... expected) {
        assertThat(decision.eligible()).isFalse();
        assertThat(decision.reasons()).containsExactly(expected);
    }

    @Test void approvedTriggeredRouteIsEligibleEndToEnd() throws Exception {
        Scenario s = scenario(true, ApprovalMode.ALL, false);
        assertThat(s.decision().eligible()).isTrue();
        assertThat(s.decision().reasons()).isEmpty();
        assertThat(s.outcome().classifications().get(ROUTE).classification())
                .isEqualTo(DeadlineRule.Classification.BENCHMARK_PASS);
        assertThat(s.outcome().classifications().get(ROUTE).flags()).contains(TRIGGERED_FLAG);
        assertThat(s.review().get(STEM).status()).isEqualTo(OperationalCostReview.Status.TRIGGERED);
        assertThat(s.call().options().costApproval()).isNotNull();
        assertThat(s.call().options().requireVerifiedAssertions()).isTrue();
    }

    @Test void absentApprovalRecordKeepsExactlyBothCostReasons() throws Exception {
        Scenario s = scenario(true, ApprovalMode.NONE, false);
        reasons(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void absentApprovalInputKeepsExactlyTheCostReason() throws Exception {
        Scenario s = scenario(true, ApprovalMode.NONE, false);
        reasons(s.call().check(s.call().options(true, null)), ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void approvalForOnlyAnotherWorkflowKeepsUnapprovedFlag() throws Exception {
        Scenario s = scenario(true, ApprovalMode.OTHER_WORKFLOW, false);
        reasons(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void staleSubjectKeepsUnapprovedFlag() throws Exception {
        Scenario s = scenario(true, ApprovalMode.STALE_SUBJECT, false);
        reasons(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void reportDigestMismatchFailsVerification() throws Exception {
        Scenario s = scenario(true, ApprovalMode.ALL, false);
        var mismatch = new ProductionSwitchEligibility.CostApprovalInput(s.approval().reportFile(), BAD_DIGEST);
        reasons(s.call().check(s.call().options(true, mismatch)),
                ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void changedFigureAndNewReportLeaveOldApprovalUnapproved() throws Exception {
        Scenario s = scenario(true, ApprovalMode.ALL, true);
        reasons(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void unflaggedRouteWithoutApprovalIsEligible() throws Exception {
        Scenario s = scenario(false, ApprovalMode.NONE, false);
        assertThat(s.call().options().costApproval()).isNull();
        assertThat(s.decision().eligible()).isTrue();
        assertThat(s.decision().reasons()).isEmpty();
    }

    @Test void approvalCannotDropUnverifiedAssertions() throws Exception {
        Scenario s = scenario(true, ApprovalMode.ALL, false);
        reasons(s.call().check(s.call().options(false, s.approval())),
                ProductionSwitchEligibility.SWITCH_ASSERTIONS_NOT_VERIFIED);
    }

    @Test void approvalAppendedAfterNotedHeadsCannotClearCostReason() throws Exception {
        Scenario s = scenario(true, ApprovalMode.LATE, false);
        EvidenceMapping mapping = EvidenceMapping.load(s.harness().run().mapping());
        FreezeRecord freeze = FreezeRecord.load(s.harness().run().freeze());
        for (var entry : s.review().entrySet()) if (entry.getValue().status() == OperationalCostReview.Status.TRIGGERED) {
            String wf = entry.getKey();
            Ledger ledger = wf.equals(STEM) ? s.harness().classA() : s.harness().classB();
            ledger.reviews().create(new ReviewRecord(APPROVAL_PREFIX + wf.toLowerCase(java.util.Locale.ROOT), LATER,
                    ledger.hash(), ReviewRecord.Kind.COST_APPROVAL, wf,
                    CostApprovals.subjectId(wf, entry.getValue(), mapping.costFigure,
                            OperationalCostReview.usesPaidBaseline(freeze, wf), s.approval().reportSha256()),
                    ReviewRecord.Outcome.COMPLETE, OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        }
        Call old = s.call();
        Call after = new Call(old.route(), old.report(), old.input(), old.run(), old.frb(), old.ledgers(),
                s.harness().heads(), old.pending(), old.options());
        assertThat(after.check(after.options()).reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }
}
