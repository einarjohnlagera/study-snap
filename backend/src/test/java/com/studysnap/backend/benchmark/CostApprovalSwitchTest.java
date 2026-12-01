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
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic combined setup, Ledger, Harness, receipt restamp, cost ledger and anchor helpers
 * copied from FrbOperatorTest, which copied RouteClassificationInputsTest.setup. */
class CostApprovalSwitchTest {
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
    private static final String OTHER_HASH = "0".repeat(64);
    private static final String JSON_SUFFIX = ".json";
    private static final String TEMP_ROOT = "java.io.tmpdir";
    private static final String COST_CAPS = "{\"schema\":1,\"caps\":{\"STAGE_1\":\"1\"}}";
    private static final String CLASSIFICATION_FIELD = "classification";
    private static final String DEADLINE_FIELD = "deadlineClassification";
    private static final String HEADS_FIELD = "ledgerHeadHashes";
    private static final String FLAGS_FIELD = "flags";
    private static final String CASES_FIELD = "cases";
    private static final String BILLED_FIELD = "billedUsd";
    private static final String CONSERVATIVE_FIELD = "conservativeUsd";
    private static final String WORKFLOW_JSON_PREFIX = "{\"workflow\":\"";
    private static final BigDecimal EXPENSIVE_RECEIPT_COST = new BigDecimal("1.00");
    private static final String NOT_ANCHORED = "not in the noted anchors";
    private static final String SET_DIFFERS = "Noted anchor set differs";
    private static final String DRIFT = "Classification drift";
    private static final String INVALID_REPORT = "report on disk is INVALID";
    private static final String CLASSIFICATION_A_PRIMARY = "classA.primary";
    private static final String SYNTHETIC = "synthetic";
    private static final KeyDefectWorkload.Parameters WORKLOAD = new KeyDefectWorkload.Parameters(
            BigDecimal.valueOf(30), BigDecimal.ONE, BigDecimal.TEN, BigDecimal.valueOf(4));
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final RouteClassificationInputs.OwnerFacts OWNER_FACTS = new RouteClassificationInputs.OwnerFacts(
            WORKLOAD, Set.of(LUNA), Set.of(MINI, PAID), false);
    private static final List<FrbOperator.Step> ALL_STEPS = List.of(FrbOperator.Step.values());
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
        Files.writeString(plan, "{\"stems\":[{\"stem\":\"" + STEM + "\",\"count\":1}],\"expansion\":["
                + WORKFLOW_JSON_PREFIX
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
                for (JsonNode row : receipt.get(CASES_FIELD))
                    ((ObjectNode) row).put(CONSERVATIVE_FIELD, EXPENSIVE_RECEIPT_COST).put(BILLED_FIELD, EXPENSIVE_RECEIPT_COST);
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

    private static FrbOperator.Sources sources(Harness h, Map<Path, String> notes,
            Map<String, FindingsLedger.ExternalHeads> fresh,
            List<ProductionSwitchEligibility.CostLedgerInput> cost) {
        return new FrbOperator.Sources(h.setup().bundleSources(), h.run(), h.setup().frb(), notes, h.routeLedgers(),
                fresh, OWNER_FACTS, cost);
    }

    private static FrbOperator.Sources sources(Harness h) {
        return sources(h, notes(h.setup().frb().provenance()), h.heads(), null);
    }

    private static final String TRIGGERED_FLAG = CostApprovals.TRIGGERED_PREFIX + TIP;
    private static final String FINANCIAL_REPORT = "financial-report.json";
    private static final String COST_EVIDENCE_PREFIX = "cost-evidence-";
    private static final String TIP_CASE = "tip";
    private static final String HIGH_COST = "100.00";
    private static final String LOW_COST = "0.01";
    private static final String TAMPERED = "tampered";
    private static final String CHANGED_COST = "101.00";
    private static final String COST_CONCERN_ID = "cost_concern";
    private static final String AFTER_LATER = "2026-11-16T00:09:00Z";
    private static final String APPROVAL_ID = "cost_approval_tip";

    private record Scenario(Harness harness, List<ProductionSwitchEligibility.CostLedgerInput> cost,
            ProductionSwitchEligibility.CostApprovalInput approval, FrbOperator.Outcome outcome) {
        ProductionSwitchEligibility.Decision decision() { return outcome.decisions().get(ROUTE); }
        ProductionSwitchEligibility.Decision check(ProductionSwitchEligibility.SwitchOptions options) {
            ResultsPipeline.FrbInput bound = new ResultsPipeline.FrbInput(outcome.assembled().bundle(),
                    harness.setup().frb().reserveRecordFile(), harness.setup().frb().verification(),
                    harness.setup().frb().provenance(), outcome.built().inputs(), true);
            return ProductionSwitchEligibility.checkWithOptions(ROUTE, outcome.built().reports().get(ROUTE),
                    outcome.built().inputs().get(ROUTE), harness.run(), bound, harness.ledgerMap(),
                    harness.heads(), outcome.built().pendingRoutes(), options);
        }
        ProductionSwitchEligibility.SwitchOptions options(ProductionSwitchEligibility.CostApprovalInput value) {
            return new ProductionSwitchEligibility.SwitchOptions(cost, true, true, true,
                    harness.setup().bundleSources(), true, value);
        }
    }

    /** Copy helper from ReportRecomputationTest; changes one record component for an isolated assertion. */
    private static <T> T copyRecord(T source, String component, Object replacement) throws Exception {
        java.lang.reflect.RecordComponent[] fields = source.getClass().getRecordComponents();
        Class<?>[] types = new Class<?>[fields.length];
        Object[] values = new Object[fields.length];
        for (int index = 0; index < fields.length; index++) {
            types[index] = fields[index].getType();
            values[index] = fields[index].getName().equals(component) ? replacement
                    : fields[index].getAccessor().invoke(source);
        }
        var constructor = source.getClass().getDeclaredConstructor(types);
        constructor.setAccessible(true);
        @SuppressWarnings("unchecked") T result = (T) constructor.newInstance(values);
        return result;
    }

    private static void setReceiptCost(Path receipt, String id, String amount)
            throws Exception {
        ObjectNode body = (ObjectNode) IntegritySupport.JSON.readTree(receipt.toFile());
        for (JsonNode item : body.path(CASES_FIELD)) if (id.equals(item.path("id").asText())) {
            ((ObjectNode) item).put(BILLED_FIELD, new BigDecimal(amount));
            ((ObjectNode) item).put(CONSERVATIVE_FIELD, new BigDecimal(amount));
        }
        IntegritySupport.JSON.writeValue(receipt.toFile(), body);
    }

    private Scenario scenario(boolean approve) throws Exception {
        return scenario(approve, HIGH_COST, LOW_COST, false, false);
    }

    private Scenario scenario(boolean approve, String tipCost, String noteCost,
            boolean zeroTipBaseline) throws Exception {
        return scenario(approve, tipCost, noteCost, zeroTipBaseline, false);
    }

    private Scenario scenario(boolean approve, String tipCost, String noteCost,
            boolean zeroTipBaseline, boolean withdraw) throws Exception {
        Setup setup = setup(true, false);
        // Copy OperationalCostReviewTest.setCost: only the TIP primary candidate becomes expensive.
        setReceiptCost(setup.run().candidate().receipt(), CASE_ONE, noteCost);
        setReceiptCost(setup.run().candidate().receipt(), CASE_TWO, noteCost);
        setReceiptCost(setup.run().candidate().receipt(), TIP_CASE, tipCost);
        if (zeroTipBaseline) setReceiptCost(setup.run().baseline41().receipt(), TIP_CASE, "0");
        Map<String, OperationalCostReview.Result> review = ResultsPipeline.operationalCostReview(setup.run());
        Harness h = harness(setup, true);
        List<ProductionSwitchEligibility.CostLedgerInput> costs = costLedgers();
        CostReport.Rendered rendered = CostReport.render(h.run(), costs, null);
        Path report = Files.createTempDirectory(temp, COST_EVIDENCE_PREFIX).resolve(FINANCIAL_REPORT);
        CostReport.writeNew(report, rendered);
        if (approve) {
            EvidenceMapping mapping = EvidenceMapping.load(h.run().mapping());
            FreezeRecord freeze = FreezeRecord.load(h.run().freeze());
            String subject = review.get(TIP).status() == OperationalCostReview.Status.TRIGGERED
                    ? CostApprovals.subjectId(TIP, review.get(TIP), mapping.costFigure,
                            OperationalCostReview.usesPaidBaseline(freeze, TIP), rendered.sha256())
                    : "ca-" + "a".repeat(32);
            h.classB().reviews().create(new ReviewRecord(APPROVAL_ID, CREATED, h.classB().hash(),
                    ReviewRecord.Kind.COST_APPROVAL, TIP, subject, ReviewRecord.Outcome.COMPLETE,
                    OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
            if (withdraw) {
                h.classB().reviews().create(new ReviewRecord(COST_CONCERN_ID, LATER,
                        h.classB().hash(), ReviewRecord.Kind.COST_APPROVAL, TIP, subject,
                        ReviewRecord.Outcome.BLOCKING_CONCERN, OWNER,
                        ReviewRecord.SignerRole.OWNER, EVIDENCE));
                h.classB().reviews().create(new ReviewRecord("cost_withdrawal",
                        AFTER_LATER, h.classB().hash(), ReviewRecord.Kind.COST_APPROVAL,
                        TIP, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, "b".repeat(64), COST_CONCERN_ID,
                        ReviewRecord.ResolutionCode.NOT_APPLICABLE));
            }
        }
        ProductionSwitchEligibility.CostApprovalInput approval =
                new ProductionSwitchEligibility.CostApprovalInput(report, rendered.sha256());
        FrbOperator.Sources source = new FrbOperator.Sources(h.setup().bundleSources(), h.run(),
                h.setup().frb(), notes(h.setup().frb().provenance()), h.routeLedgers(), h.heads(),
                OWNER_FACTS, costs, approval);
        FrbOperator.Outcome outcome = FrbOperator.run(source);
        assertThat(outcome.failure()).isNull();
        assertThat(outcome.failedStep()).isNull();
        return new Scenario(h, costs, approval, outcome);
    }

    private static void blocked(ProductionSwitchEligibility.Decision decision, String reason) {
        assertThat(decision.eligible()).isFalse();
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED, reason);
    }

    private Map<String, String> syntheticNonKeyFiles() throws Exception {
        Map<String, String> hashes = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(temp)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String name = path.getFileName().toString();
                if (!name.contains("key") && !name.endsWith(".placement.json"))
                    hashes.put(temp.relativize(path).toString(), FreezeRecord.sha256(path));
            }
        }
        return hashes;
    }

    @Test void approvedTriggeredReviewClearsOnlyTheSwitchTimeCostReason() throws Exception {
        Scenario s = scenario(true);
        assertThat(s.decision().reasons()).doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(s.decision().reasons())
                .containsExactly(ProductionSwitchEligibility.CLASSIFICATION_BLOCKS_SWITCH);
        FrbClassification atSwitch = ResultsPipeline.classifyFrbRoutes(s.outcome().built().reports(),
                s.outcome().built().inputs(), s.outcome().built().pendingRoutes()).get(ROUTE);
        assertThat(atSwitch.flags()).containsExactly("REVIEWS_NOT_MACHINE_CHECKED");
        RouteVerdictCalculator.RouteReport routeReport = s.outcome().built().reports().get(ROUTE);
        FrbClassificationInput classificationInput = s.outcome().built().inputs().get(ROUTE);
        ReviewComposition.ComposedReviewCheck check = classificationInput.reviewCheck();
        assertThat(routeReport.workflows().keySet()).isEqualTo(check.coveredWorkflows());
        assertThat(routeReport.parameterSha256()).isEqualTo(check.parametersSha256());
        assertThat(classificationInput.ledgerHeadHashes()).isEqualTo(check.heads());
        assertThat(DeadlineRule.uncoveredDispositionIds(atSwitch.causes(), check)).isNotEmpty();
        assertThat(FreezeRecord.sha256(s.approval().reportFile())).isEqualTo(s.approval().reportSha256());
        assertThat(s.outcome().classifications().get(ROUTE).flags()).contains(TRIGGERED_FLAG);
        assertThat(s.outcome().classifications().get(ROUTE).blocksProductionSwitch()).isTrue();
        JsonNode written = IntegritySupport.JSON.readTree(s.harness().run().report().toFile());
        assertThat(written.path(CLASSIFICATION_FIELD).path(ROUTE).path(FLAGS_FIELD).toString())
                .contains(TRIGGERED_FLAG);
        assertThat(written.path(CLASSIFICATION_FIELD).path(ROUTE).path("blocksProductionSwitch").asBoolean())
                .isTrue();
        assertThat(s.check(s.options(null)).reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    @Test void absentApprovalKeepsTheCostReason() throws Exception {
        Scenario s = scenario(false);
        blocked(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
    }

    @Test void switchCheckLeavesSyntheticNonKeyEvidenceBytesAndPathsUntouched() throws Exception {
        Scenario s = scenario(true);
        Map<String, String> before = syntheticNonKeyFiles();
        assertThat(s.check(s.options(s.approval())).reasons())
                .doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(syntheticNonKeyFiles()).isEqualTo(before);
    }

    @Test void withdrawnApprovalStaysWithdrawnEvenAfterASecondCompletion() throws Exception {
        Scenario s = scenario(true, HIGH_COST, LOW_COST, false, true);
        blocked(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
        ReviewRecord first = approvalRecord(s);
        s.harness().classB().reviews().create(new ReviewRecord("cost_completion_again",
                "2026-11-16T00:10:00Z", s.harness().classB().hash(),
                ReviewRecord.Kind.COST_APPROVAL, TIP, first.subjectId(), ReviewRecord.Outcome.COMPLETE,
                OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        assertThat(CostApprovals.derive(List.of(s.harness().classB().ledger()), ROUTE,
                ResultsPipeline.operationalCostReview(s.harness().run()),
                FrozenGateParameters.load(s.harness().run().parameters()),
                EvidenceMapping.load(s.harness().run().mapping()),
                FreezeRecord.load(s.harness().run().freeze()), FreezeRecord.sha256(s.harness().run().freeze()),
                s.approval().reportFile(), s.approval().reportSha256()).approvedFlags()).isEmpty();
    }

    @Test void missingFinancialReportFailsClosed() throws Exception {
        Scenario s = scenario(true);
        Files.delete(s.approval().reportFile());
        blocked(s.check(s.options(s.approval())), ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void wrongReportDigestFailsClosed() throws Exception {
        Scenario s = scenario(true);
        ProductionSwitchEligibility.CostApprovalInput wrong =
                new ProductionSwitchEligibility.CostApprovalInput(s.approval().reportFile(), "b".repeat(64));
        blocked(s.check(s.options(wrong)), ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void absentOperationalCostReviewOptionKeepsTheReason() throws Exception {
        Scenario s = scenario(true);
        var o = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, true, false,
                s.harness().setup().bundleSources(), true, s.approval());
        blocked(s.check(o), ProductionSwitchEligibility.COST_APPROVAL_OPTIONS_INCOMPLETE);
    }

    @Test void absentOwnerAttestationsOptionKeepsTheReason() throws Exception {
        Scenario s = scenario(true);
        var o = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, false, true,
                s.harness().setup().bundleSources(), true, s.approval());
        blocked(s.check(o), ProductionSwitchEligibility.COST_APPROVAL_OPTIONS_INCOMPLETE);
    }

    @Test void absentReportRecomputationOptionKeepsTheReason() throws Exception {
        Scenario s = scenario(true);
        var o = new ProductionSwitchEligibility.SwitchOptions(s.cost(), false, true, true,
                s.harness().setup().bundleSources(), true, s.approval());
        blocked(s.check(o), ProductionSwitchEligibility.COST_APPROVAL_OPTIONS_INCOMPLETE);
    }

    @Test void legacySwitchOptionsKeepTriggeredReason() throws Exception {
        Scenario s = scenario(true);
        var old3 = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, true);
        var old4 = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, true, true);
        var old6 = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, true, true,
                s.harness().setup().bundleSources(), true);
        assertThat(s.check(old3).reasons()).doesNotContain(
                ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(s.check(old4).reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(s.check(old6).reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(s.check(old3)).isEqualTo(s.check(new ProductionSwitchEligibility.SwitchOptions(
                s.cost(), true, true, false, null, false, null)));
        assertThat(s.check(old4)).isEqualTo(s.check(new ProductionSwitchEligibility.SwitchOptions(
                s.cost(), true, true, true, null, false, null)));
        assertThat(s.check(old6)).isEqualTo(s.check(new ProductionSwitchEligibility.SwitchOptions(
                s.cost(), true, true, true, s.harness().setup().bundleSources(), true, null)));
        assertThat(old3.costApproval()).isNull();
        assertThat(old4.costApproval()).isNull();
        assertThat(old6.costApproval()).isNull();
    }

    @Test void invalidApprovalInputIsNamed() {
        assertThatThrownBy(() -> new ProductionSwitchEligibility.CostApprovalInput(null, EVIDENCE))
                .isInstanceOf(ProductionSwitchEligibility.InvalidCostApprovalInput.class);
        Path file = temp.resolve(FINANCIAL_REPORT);
        String uppercase = "A".repeat(64);
        assertThatThrownBy(() -> new ProductionSwitchEligibility.CostApprovalInput(file, uppercase))
                .isInstanceOf(ProductionSwitchEligibility.InvalidCostApprovalInput.class);
    }


    @Test void changedReportDigestDoesNotReuseAnEarlierApproval() throws Exception {
        Scenario s = scenario(true);
        CostReport.Assumptions assumptions = new CostReport.Assumptions("owner exchange estimate",
                BigDecimal.ONE, "owner usage estimate", Map.of());
        CostReport.Rendered changed = CostReport.render(s.harness().run(), s.cost(), assumptions);
        assertThat(changed.sha256()).isNotEqualTo(s.approval().reportSha256());
        Path file = Files.createTempDirectory(temp, COST_EVIDENCE_PREFIX).resolve(FINANCIAL_REPORT);
        CostReport.writeNew(file, changed);
        var approval = new ProductionSwitchEligibility.CostApprovalInput(file, changed.sha256());
        blocked(s.check(s.options(approval)), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
    }

    @Test void changedFigureWithFreshReportDoesNotReuseAnEarlierApproval() throws Exception {
        Scenario s = scenario(true);
        setReceiptCost(s.harness().run().candidate().receipt(), TIP_CASE, CHANGED_COST);
        CostReport.Rendered changed = CostReport.render(s.harness().run(), s.cost(), null);
        Path file = Files.createTempDirectory(temp, COST_EVIDENCE_PREFIX).resolve(FINANCIAL_REPORT);
        CostReport.writeNew(file, changed);
        var approval = new ProductionSwitchEligibility.CostApprovalInput(file, changed.sha256());
        blocked(s.check(s.options(approval)), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
    }

    @Test void tamperedFinancialReportFailsClosed() throws Exception {
        Scenario s = scenario(true);
        Files.writeString(s.approval().reportFile(), TAMPERED);
        blocked(s.check(s.options(s.approval())), ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void twoTriggeredWorkflowsNeedBothApprovals() throws Exception {
        Scenario s = scenario(true, HIGH_COST, HIGH_COST, false);
        Map<String, OperationalCostReview.Result> review = ResultsPipeline.operationalCostReview(s.harness().run());
        assertThat(review.get(STEM).status()).isEqualTo(OperationalCostReview.Status.TRIGGERED);
        blocked(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
        assertThat(s.outcome().classifications().get(ROUTE).flags())
                .contains(CostApprovals.TRIGGERED_PREFIX + STEM, TRIGGERED_FLAG);
        List<FindingsLedger> routeLedgers = s.harness().ledgers().stream().map(Ledger::ledger).toList();
        CostApprovals.Result approvals = CostApprovals.derive(routeLedgers, ROUTE, review,
                FrozenGateParameters.load(s.harness().run().parameters()),
                EvidenceMapping.load(s.harness().run().mapping()),
                FreezeRecord.load(s.harness().run().freeze()), FreezeRecord.sha256(s.harness().run().freeze()),
                s.approval().reportFile(), s.approval().reportSha256());
        assertThat(approvals.findings()).anySatisfy(finding -> {
            assertThat(finding.workflow()).isEqualTo(STEM);
            assertThat(finding.status()).isEqualTo(CostApprovals.Status.NOT_APPROVED);
        });
    }

    @Test void undeterminedWorkflowCannotBeApprovedByALookingRecord() throws Exception {
        Scenario s = scenario(true, HIGH_COST, LOW_COST, true);
        Map<String, OperationalCostReview.Result> review = ResultsPipeline.operationalCostReview(s.harness().run());
        assertThat(review.get(TIP).status()).isEqualTo(OperationalCostReview.Status.UNDETERMINED);
        blocked(s.decision(), ProductionSwitchEligibility.COST_APPROVAL_FLAGS_UNAPPROVED);
    }

    @Test void cleanRouteIgnoresMissingReport() throws Exception {
        Scenario s = scenario(false, LOW_COST, LOW_COST, false);
        assertThat(OperationalCostReview.flagsByRoute(ResultsPipeline.operationalCostReview(s.harness().run()),
                FrozenGateParameters.load(s.harness().run().parameters())).getOrDefault(ROUTE, new TreeSet<>()))
                .isEmpty();
        var missing = new ProductionSwitchEligibility.CostApprovalInput(
                temp.resolve("missing-financial-report.json"), EVIDENCE);
        assertThat(s.check(s.options(missing)).reasons())
                .doesNotContain(ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED,
                        ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }

    private static ProductionSwitchEligibility.Decision checkWithHeads(Scenario s,
            Map<String, FindingsLedger.ExternalHeads> heads) {
        ResultsPipeline.FrbInput bound = new ResultsPipeline.FrbInput(s.outcome().assembled().bundle(),
                s.harness().setup().frb().reserveRecordFile(), s.harness().setup().frb().verification(),
                s.harness().setup().frb().provenance(), s.outcome().built().inputs(), true);
        return ProductionSwitchEligibility.checkWithOptions(ROUTE, s.outcome().built().reports().get(ROUTE),
                s.outcome().built().inputs().get(ROUTE), s.harness().run(), bound,
                s.harness().ledgerMap(), heads, s.outcome().built().pendingRoutes(), s.options(s.approval()));
    }

    private static ReviewRecord approvalRecord(Scenario s) {
        return s.harness().classB().reviews().records().stream()
                .filter(record -> record.kind() == ReviewRecord.Kind.COST_APPROVAL)
                .findFirst().orElseThrow();
    }

    @Test void staleHeadReturnsBeforeFinancialVerification() throws Exception {
        Scenario s = scenario(true);
        Map<String, FindingsLedger.ExternalHeads> oldHeads = s.harness().heads();
        ReviewRecord old = approvalRecord(s);
        s.harness().classB().reviews().create(new ReviewRecord("later_cost_approval", LATER,
                s.harness().classB().hash(), ReviewRecord.Kind.COST_APPROVAL, TIP,
                old.subjectId(), ReviewRecord.Outcome.COMPLETE, OWNER, ReviewRecord.SignerRole.OWNER,
                EVIDENCE));
        blocked(checkWithHeads(s, oldHeads), ProductionSwitchEligibility.LEDGER_CHECK_FAILED);
        Files.writeString(s.approval().reportFile(), TAMPERED);
        ProductionSwitchEligibility.Decision decision = checkWithHeads(s, oldHeads);
        blocked(decision, ProductionSwitchEligibility.LEDGER_CHECK_FAILED);
        assertThat(decision.reasons()).doesNotContain(
                ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void openConcernPreventsClearingBeforeFinancialVerification() throws Exception {
        Scenario s = scenario(true);
        ReviewRecord old = approvalRecord(s);
        s.harness().classB().reviews().create(new ReviewRecord(COST_CONCERN_ID, LATER,
                s.harness().classB().hash(), ReviewRecord.Kind.COST_APPROVAL, TIP,
                old.subjectId(), ReviewRecord.Outcome.BLOCKING_CONCERN, OWNER,
                ReviewRecord.SignerRole.OWNER, EVIDENCE));
        ProductionSwitchEligibility.Decision perfect = s.check(s.options(s.approval()));
        blocked(perfect, ProductionSwitchEligibility.COMPOSITION_FAILED);
        assertThat(perfect.reasons()).doesNotContain(
                ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
        Files.writeString(s.approval().reportFile(), TAMPERED);
        ProductionSwitchEligibility.Decision decision = s.check(s.options(s.approval()));
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.COST_REVIEW_REQUIRED,
                        ProductionSwitchEligibility.COMPOSITION_FAILED)
                .doesNotContain(ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }


    @Test void reportFromAnotherRunWithIdenticalFiguresFailsOnFrozenInputs() throws Exception {
        Scenario first = scenario(true);
        Scenario other = scenario(false);
        assertThat(ResultsPipeline.operationalCostReview(first.harness().run()))
                .isEqualTo(ResultsPipeline.operationalCostReview(other.harness().run()));
        assertThat(FreezeRecord.sha256(first.harness().run().freeze()))
                .isNotEqualTo(FreezeRecord.sha256(other.harness().run().freeze()));
        blocked(first.check(first.options(other.approval())),
                ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void verifiedReportWithDifferentEmbeddedFiguresFails() throws Exception {
        Scenario s = scenario(true);
        setReceiptCost(s.harness().run().candidate().receipt(), TIP_CASE, CHANGED_COST);
        CostReport.Rendered changed = CostReport.render(s.harness().run(), s.cost(), null);
        Path path = Files.createTempDirectory(temp, COST_EVIDENCE_PREFIX).resolve(FINANCIAL_REPORT);
        CostReport.writeNew(path, changed);
        setReceiptCost(s.harness().run().candidate().receipt(), TIP_CASE, HIGH_COST);
        var other = new ProductionSwitchEligibility.CostApprovalInput(path, changed.sha256());
        blocked(s.check(s.options(other)), ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }

    @Test void verifiedAssertionsReasonStillBlocksWhenModeIsOff() throws Exception {
        Scenario s = scenario(true);
        var options = new ProductionSwitchEligibility.SwitchOptions(s.cost(), true, true, true,
                s.harness().setup().bundleSources(), false, s.approval());
        ProductionSwitchEligibility.Decision decision = s.check(options);
        assertThat(decision.reasons()).doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.SWITCH_ASSERTIONS_NOT_VERIFIED);
        assertThat(decision.eligible()).isFalse();
    }

    @Test void pendingReviewItemStillBlocksAfterCostApproval() throws Exception {
        Scenario s = scenario(true);
        ResultsPipeline.FrbInput bound = new ResultsPipeline.FrbInput(s.outcome().assembled().bundle(),
                s.harness().setup().frb().reserveRecordFile(), s.harness().setup().frb().verification(),
                s.harness().setup().frb().provenance(), s.outcome().built().inputs(), true);
        ProductionSwitchEligibility.Decision decision = ProductionSwitchEligibility.checkWithOptions(ROUTE,
                s.outcome().built().reports().get(ROUTE), s.outcome().built().inputs().get(ROUTE),
                s.harness().run(), bound, s.harness().ledgerMap(), s.harness().heads(), Set.of(ROUTE),
                s.options(s.approval()));
        assertThat(decision.reasons()).doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.PENDING_REVIEW_ITEMS);
        assertThat(decision.eligible()).isFalse();
    }

    @Test void openOwnerVetoStillBlocksAnOtherwiseValidCostApproval() throws Exception {
        Scenario s = scenario(true);
        Ledger classA = s.harness().classA();
        String itemId = PairMap.fromPackets(classA.context().packetDirectory()).blindItemIds()
                .stream().sorted().findFirst().orElseThrow();
        String findingId = "owner_veto_finding";
        classA.safety().create(new SafetyFinding(findingId, LATER, classA.hash(), itemId,
                STEM, null, List.of(ROUTE), "Incorrect answer", "reviewer",
                SafetyFinding.Attribution.GENERATOR, false), null);
        classA.reviews().create(new ReviewRecord("owner_veto_review", AFTER_LATER, classA.hash(),
                ReviewRecord.Kind.OWNER_VETO, STEM, findingId,
                ReviewRecord.Outcome.BLOCKING_CONCERN, OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        ProductionSwitchEligibility.Decision decision = s.check(s.options(s.approval()));
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.OWNER_VETO_DIFFERS_FROM_LEDGER,
                ProductionSwitchEligibility.COST_REVIEW_REQUIRED)
                .doesNotContain(ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
        assertThat(decision.eligible()).isFalse();
    }

    @Test void recordedLedgerStopIsNotClearedByFinancialApproval() throws Exception {
        Scenario s = scenario(true);
        var ledgerInput = s.cost().getFirst();
        try (StageCapLedger opened = StageCapLedger.open(ledgerInput.ledgerFile(),
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE), false)) {
            opened.stop("OWNER_STOP");
        }
        Set<String> produced = CostEvidenceProducer.produce(ledgerInput.ledgerFile(),
                ledgerInput.approved()).flags();
        assertThat(produced).anyMatch(flag -> flag.startsWith("COST_STOP_RECORDED:"));
        FrbClassificationInput original = s.outcome().built().inputs().get(ROUTE);
        FrbClassificationInput matched = new FrbClassificationInput(original.openSafetyFindingIds(),
                original.openDisputeIds(), original.missingRequiredReviews(), produced,
                original.establishedOperationalCaseIds(), original.ledgerFailure(), original.solRecommended(),
                original.ownerVetoFindingIds(), original.expansionOutcomeByWorkflow(),
                original.ledgerHeadHashes(), original.reviewCheck());
        ResultsPipeline.FrbInput bound = new ResultsPipeline.FrbInput(s.outcome().assembled().bundle(),
                s.harness().setup().frb().reserveRecordFile(), s.harness().setup().frb().verification(),
                s.harness().setup().frb().provenance(), s.outcome().built().inputs(), true);
        ProductionSwitchEligibility.Decision matching = ProductionSwitchEligibility.checkWithOptions(ROUTE,
                s.outcome().built().reports().get(ROUTE), matched, s.harness().run(), bound,
                s.harness().ledgerMap(), s.harness().heads(), s.outcome().built().pendingRoutes(),
                s.options(s.approval()));
        assertThat(matching.reasons()).doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED,
                ProductionSwitchEligibility.COST_FLAGS_DIFFER_FROM_LEDGER,
                ProductionSwitchEligibility.COST_EVIDENCE_NOT_LEDGER_BACKED);
        assertThat(matching.reasons()).contains(ProductionSwitchEligibility.CLASSIFICATION_BLOCKS_SWITCH);
        assertThat(matching.eligible()).isFalse();
        RouteVerdictCalculator.RouteReport originalReport = s.outcome().built().reports().get(ROUTE);
        Map<String, RouteVerdictCalculator.WorkflowReport> withoutDispositions = new TreeMap<>();
        for (var entry : originalReport.workflows().entrySet())
            withoutDispositions.put(entry.getKey(), copyRecord(entry.getValue(), "dispositionsByValue", Map.of()));
        RouteVerdictCalculator.RouteReport isolated = copyRecord(originalReport, "workflows",
                Map.copyOf(withoutDispositions));
        FrbClassification classification = ResultsPipeline.classifyFrbRoutes(Map.of(ROUTE, isolated),
                Map.of(ROUTE, matched), Set.of()).get(ROUTE);
        assertThat(classification.flags()).containsExactlyElementsOf(produced);
        assertThat(classification.blocksProductionSwitch()).isTrue();
        ProductionSwitchEligibility.Decision isolatedDecision = ProductionSwitchEligibility.checkWithOptions(ROUTE,
                isolated, matched, s.harness().run(), bound, s.harness().ledgerMap(), s.harness().heads(),
                Set.of(), s.options(s.approval()));
        assertThat(isolatedDecision.reasons()).contains(ProductionSwitchEligibility.CLASSIFICATION_BLOCKS_SWITCH);
        ProductionSwitchEligibility.Decision differing = s.check(s.options(s.approval()));
        assertThat(differing.reasons()).contains(ProductionSwitchEligibility.COST_FLAGS_DIFFER_FROM_LEDGER);
        assertThat(differing.eligible()).isFalse();
    }

    @Test void operatorRecordingCheckerReceivesTheOptionalApproval() throws Exception {
        Scenario s = scenario(true);
        ResultsPipeline.FrbRunInput old = s.harness().run();
        ResultsPipeline.FrbRunInput freshRun = new ResultsPipeline.FrbRunInput(old.repoRoot(), old.freeze(),
                old.parameters(), old.mapping(), old.manifests(), old.baselineMini(), old.baseline41(),
                old.candidate(), old.reserves(), old.compatibilityReports(), old.headCommitTime(),
                old.ownerDispositions(), temp.resolve("second-frb-report.json"), old.synthetic());
        FrbOperator.Sources source = new FrbOperator.Sources(s.harness().setup().bundleSources(), freshRun,
                s.harness().setup().frb(), notes(s.harness().setup().frb().provenance()),
                s.harness().routeLedgers(), s.harness().heads(), OWNER_FACTS, s.cost(), s.approval());
        List<ProductionSwitchEligibility.CostApprovalInput> seen = new ArrayList<>();
        FrbOperator.Outcome outcome = FrbOperator.run(source, ResultsPipeline::runFrb,
                (route, report, input, run, frb, ledgers, heads, pending, options) -> {
                    seen.add(options.costApproval());
                    return ProductionSwitchEligibility.checkWithOptions(route, report, input, run, frb,
                            ledgers, heads, pending, options);
                });
        assertThat(outcome.failedStep()).isNull();
        assertThat(seen).containsExactly(s.approval());
        assertThat(outcome.decisions().get(ROUTE).reasons())
                .doesNotContain(ProductionSwitchEligibility.COST_REVIEW_REQUIRED);
    }


    @Test void operatorOpenConcernAtBuildKeepsCostReasonWithoutFinancialVerification() throws Exception {
        Scenario s = scenario(true);
        ReviewRecord old = approvalRecord(s);
        s.harness().classB().reviews().create(new ReviewRecord("cost_concern_build", LATER,
                s.harness().classB().hash(), ReviewRecord.Kind.COST_APPROVAL, TIP,
                old.subjectId(), ReviewRecord.Outcome.BLOCKING_CONCERN, OWNER,
                ReviewRecord.SignerRole.OWNER, EVIDENCE));
        ResultsPipeline.FrbRunInput previous = s.harness().run();
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(previous.repoRoot(), previous.freeze(),
                previous.parameters(), previous.mapping(), previous.manifests(), previous.baselineMini(),
                previous.baseline41(), previous.candidate(), previous.reserves(),
                previous.compatibilityReports(), previous.headCommitTime(), previous.ownerDispositions(),
                temp.resolve("concern-frb-report.json"), previous.synthetic());
        FrbOperator.Sources source = new FrbOperator.Sources(s.harness().setup().bundleSources(), run,
                s.harness().setup().frb(), notes(s.harness().setup().frb().provenance()),
                s.harness().routeLedgers(), s.harness().heads(), OWNER_FACTS, s.cost(), s.approval());
        FrbOperator.Outcome outcome = FrbOperator.run(source);
        assertThat(outcome.failedStep()).isNull();
        assertThat(outcome.built().inputs().get(ROUTE).reviewCheck()).isNull();
        ProductionSwitchEligibility.Decision decision = outcome.decisions().get(ROUTE);
        blocked(decision, ProductionSwitchEligibility.EVALUATION_FAILED);
        assertThat(decision.reasons()).doesNotContain(
                ProductionSwitchEligibility.COST_APPROVAL_VERIFICATION_FAILED);
    }


    @Test void reportMismatchRemainsABlockingReasonBesideApprovedCostEvidence() throws Exception {
        Scenario s = scenario(true);
        RouteVerdictCalculator.RouteReport original = s.outcome().built().reports().get(ROUTE);
        RouteVerdictCalculator.RouteReport changed = new RouteVerdictCalculator.RouteReport(
                RouteVerdictCalculator.Verdict.INCONCLUSIVE, original.failedTiers(),
                original.inconclusiveTiers(), original.d(), original.isolatedCriticalIncident(),
                original.parameterSha256(), original.workflows(), original.frb());
        ResultsPipeline.FrbInput bound = new ResultsPipeline.FrbInput(s.outcome().assembled().bundle(),
                s.harness().setup().frb().reserveRecordFile(), s.harness().setup().frb().verification(),
                s.harness().setup().frb().provenance(), s.outcome().built().inputs(), true);
        ProductionSwitchEligibility.Decision decision = ProductionSwitchEligibility.checkWithOptions(ROUTE,
                changed, s.outcome().built().inputs().get(ROUTE), s.harness().run(), bound,
                s.harness().ledgerMap(), s.harness().heads(), s.outcome().built().pendingRoutes(),
                s.options(s.approval()));
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.REPORT_DIFFERS_FROM_RECOMPUTATION);
        assertThat(decision.eligible()).isFalse();
    }
}
