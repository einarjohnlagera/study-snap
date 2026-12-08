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
 * ENG-25c-1b: the file-backed assembly of a declared zero-pair class-A export, its binding to the run and to
 * the declaration, and the whole operator flow on a partial zero-pair run (one class-A export zero-pair, the
 * other class-A export and class B sealed). The combined fixture is copied privately from FrbOperatorTest
 * (itself copied from RouteClassificationInputsTest and FrbBundleAssemblerTest): it starts from
 * ZeroPairFixtures.build, adds the frozen spot-check plan to the freeze and the run, re-stamps every receipt
 * against the new freeze, then runs the real scoped zero-pair exporter and a sealed export for the other
 * class-A workflow. An all-zero-pair run (empty class-A exports) is exercised by the WholeRunZeroPair tests (ENG-25c-2b).
 */
class ZeroPairAssemblyTest {
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String FIXTURE_ROUTE = ZeroPairFixtures.ROUTE;
    private static final String ZERO_WORKFLOW = ZeroPairFixtures.WORKFLOW;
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

    private record Combined(ZeroPairFixtures.Built built, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, ClassASources aSources, ClassBSources b, ZeroPairSources zero,
            ZeroPairExports.Declaration declaration, FrbBundleAssembler.Assembled assembled, String miniArm,
            String paidArm) {
        FrbBundleAssembler.Sources sources() {
            return new FrbBundleAssembler.Sources(List.of(aSources), b, List.of(zero));
        }
        ResultsPipeline.PrimaryExport aPrimary() { return frb.provenance().primaries().getFirst(); }
        RouteClassificationInputs.OwnerFacts owner() {
            return new RouteClassificationInputs.OwnerFacts(WORKLOAD, Set.of(built.freshArm),
                    Set.of(miniArm, paidArm), false);
        }
    }

    // ---- the combined fixture ----

    private Combined combined() throws Exception {
        return combined(ZeroPairFixtures.FRESH_FAILS, 2);
    }

    private Combined combined(ZeroPairFixtures.Plan plan, int zeroCases) throws Exception {
        ZeroPairFixtures.Built built = ZeroPairFixtures.build(temp, zeroCases, 2, plan);
        ResultsPipeline.FrbRunInput original = built.run;
        Path base = Files.createTempDirectory(temp, "combined-");
        Path planFile = base.resolve("spot-plan.json");
        Files.writeString(planFile, SPOT_CHECK_PLAN_TEXT);
        // The zero-pair workflow joins the route that already carries the class-B workflow, as every real
        // route does: a route with no class-B workflow cannot be composed (PostLockContext.requiredClassBWorkflows).
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(original.parameters().toFile());
        ((ObjectNode) gates.path("workflows").path(ZERO_WORKFLOW)).put("route", ROUTE);
        ((ObjectNode) gates.path("routes")).remove(FIXTURE_ROUTE);
        ((ArrayNode) gates.path("routes").path(ROUTE).path("workflows")).add(ZERO_WORKFLOW);
        Files.write(original.parameters(), IntegritySupport.JSON.writeValueAsBytes(gates));
        detached(original.parameters());
        Files.write(original.repoRoot().resolve(PARAMS), Files.readAllBytes(original.parameters()));
        ObjectNode freezeJson = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(original.freeze()));
        freezeJson.put("parametersSha256", FreezeRecord.sha256(original.parameters()));
        ((ObjectNode) freezeJson.get("baselineModelsByRoute")).remove(FIXTURE_ROUTE);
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

        ClassABlindPacketExport.Export zeroExport = built.export(Files.createDirectories(base.resolve("zero-pair")));
        assertThat(zeroExport.itemCount()).isZero();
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

        ResultsPipeline.FrbInput prior = built.base.frb();
        ResultsPipeline.ReserveVerification verification = prior.verification();
        Path primaryRoot = verification.sealFile().getParent();
        ArmKeyAccess.OpenedKey primaryOpened = ArmKeyAccess.open(primaryRoot.resolve(ARM_KEY_FILE),
                verification.sealFile(), List.of(ArmKeyGateFixtures.binding(verification.primaryLockFile(),
                        verification.sealFile(), verification.scoresFile())), Set.of(LockRecord.Kind.PRIMARY),
                primaryRoot.resolve(ASSEMBLER_ACCESS_LOG), OPENED, "zero pair assembly test primary");
        ClassBExport primary = new ClassBExport(verification.packetDirectory(), verification.scoresFile(),
                SCORERS, primaryOpened);
        ClassBSources b = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), primary, Map.of(), prior.reserveRecordFile(),
                verification.sealFile(), verification.primaryLockFile());
        ZeroPairSources zero = new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(),
                Map.copyOf(manifests), declaration);
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(
                new FrbBundleAssembler.Sources(List.of(aSources), b, List.of(zero)));
        ResultsPipeline.PrimaryExport aPrimary = new ResultsPipeline.PrimaryExport(root.resolve(ACCESS_LOG_NAME),
                seal, lock, p.getParent(), a.exclusionsFileOrNull(), a.expectedExclusionsSha256OrNull());
        ResultsPipeline.PrimaryExport bPrimary = prior.provenance().primaries().getLast();
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), prior.reserveRecordFile(),
                verification, new ResultsPipeline.ProvenanceLogs(List.of(aPrimary, bPrimary), Map.of(),
                        List.of(declaration)));
        return new Combined(built, run, frb, aSources, b, zero, declaration, assembled, miniArm, paidArm);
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
    }

    private static FindingsLedger.ExternalHead external(PostLockStoreIndex.Head head) {
        return new FindingsLedger.ExternalHead(head.seq(), head.sha256());
    }

    private Harness harness(Combined combined) throws Exception {
        List<Ledger> ledgers = new ArrayList<>();
        List<ResultsPipeline.PrimaryExport> primaries = combined.frb().provenance().primaries();
        for (ResultsPipeline.PrimaryExport export : primaries)
            ledgers.add(ledger(export.lockFile(), export.sealFile(), export.findingsDirectory(), combined,
                    export == primaries.getFirst()));
        Harness harness = new Harness(combined, List.copyOf(ledgers));
        harness.classB().complete("class_b_complete",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.CLASS_B_WORKFLOW, TIP, TIP));
        harness.classA().complete("no_veto_note",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, STEM, ROUTE));
        harness.classB().complete("no_veto_tip",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, TIP, ROUTE));
        harness.classA().complete("no_veto_zero",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, ZERO_WORKFLOW, ROUTE));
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

    private static ResultsPipeline.FrbInput withDeclarations(ResultsPipeline.FrbInput frb,
            List<ZeroPairExports.Declaration> declarations) {
        return new ResultsPipeline.FrbInput(frb.bundle(), frb.reserveRecordFile(), frb.verification(),
                new ResultsPipeline.ProvenanceLogs(frb.provenance().primaries(), frb.provenance().reserves(),
                        declarations));
    }

    private static ResultsPipeline.FrbRunInput withManifests(ResultsPipeline.FrbRunInput run,
            Map<String, Path> manifests) {
        return new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                manifests, run.baselineMini(), run.baseline41(), run.candidate(), run.reserves(),
                run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                run.synthetic());
    }

    private static String planRole(String exportId) {
        return "classA[" + exportId + PLAN_ROLE_SUFFIX;
    }

    private static List<String> scopeIds(Combined combined) { return combined.built().ids; }

    // ---- A7: assembly, binding, switch ----

    @Test void assembleBindAndRunFrbAcceptThePartialZeroPairRun() throws Exception {
        Combined c = combined();
        var assembled = c.assembled();
        assertThat(assembled.zeroPairs()).hasSize(1);
        assertThat(assembled.zeroPairs().getFirst().declaration()).isEqualTo(c.declaration());
        assertThat(assembled.classAAssemblies()).hasSize(1);
        FrbBundleAssembler.requireBound(assembled, c.run(), c.frb());
        var evidence = assembled.bundle().evidence();
        assertThat(evidence.excludedCaseIds()).containsExactlyInAnyOrderElementsOf(scopeIds(c));
        scopeIds(c).forEach(id -> {
            assertThat(evidence.excludedReasons().get(id)).isEqualTo(PlacementSidecar.MISSING_ARM_OUTPUT);
            assertThat(evidence.requestedQuestionsByCaseId().get(id)).isEqualTo(c.built().width);
            assertThat(evidence.byCaseArm().keySet()).noneMatch(identity -> identity.startsWith(id + "\u0000"));
        });
        assertThat(assembled.digests()).containsKeys(
                ClassAEvidenceAssembler.zeroPairExclusionsRole(c.declaration().exportId()),
                planRole(c.declaration().exportId()), "freeze", "parameters", "mapping",
                "manifest.classA.primary");
        assertThat(assembled.digests().get(ClassAEvidenceAssembler.zeroPairExclusionsRole(c.declaration().exportId())))
                .isEqualTo(c.declaration().expectedExclusionsSha256());
        var result = ResultsPipeline.runFrb(c.run(), c.frb());
        assertThat(result.routes()).containsOnlyKeys(ROUTE);
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        JsonNode report = IntegritySupport.JSON.readTree(c.run().report().toFile());
        assertThat(report.path("zeroPairExports")).hasSize(1);
        assertThat(report.path("zeroPairExports").get(0).path("exportId").asText())
                .isEqualTo(c.declaration().exportId());
    }

    @Test void theZeroPairWorkflowGetsAnUnsuppliedFindingAndNoOutcome() throws Exception {
        Combined c = combined();
        var assembled = c.assembled();
        assertThat(assembled.expansionFindings()).containsOnlyKeys(STEM, ZERO_WORKFLOW);
        ExpansionOutcomes.Finding finding = assembled.expansionFindings().get(ZERO_WORKFLOW);
        assertThat(finding.supplied()).isFalse();
        assertThat(finding.outcome()).isNull();
        assertThat(finding.reason()).isEqualTo(ClassAEvidenceAssembler.ZERO_PAIR_FINDING_REASON);
        assertThat(finding.triggerPairs()).isEmpty();
        assertThat(finding.drawnPairs()).isEmpty();
        assertThat(assembled.expansionOutcomeByWorkflow()).containsOnlyKeys(STEM)
                .doesNotContainKey(ZERO_WORKFLOW);
        assertThat(assembled.expansionOutcomeByWorkflow().get(STEM)).isEqualTo(NOT_TRIGGERED);
        assertThat(assembled.expansionFindings().get(STEM).supplied()).isTrue();
    }

    @Test void bindRefusesAnExtraDeclarationAndAMissingDeclaration() throws Exception {
        Combined c = combined();
        ZeroPairExports.Declaration extra = new ZeroPairExports.Declaration("CLASS_A:OTHER-ARM",
                c.declaration().exclusionsFile(), c.declaration().expectedExclusionsSha256());
        var withExtra = withDeclarations(c.frb(), List.of(c.declaration(), extra));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withExtra))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var withNone = withDeclarations(c.frb(), List.of());
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), withNone))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var twice = withDeclarations(c.frb(), List.of(c.declaration(), c.declaration()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), twice))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
    }

    @Test void bindRefusesADeclaredIdWithADifferentFileOrDigest() throws Exception {
        Combined c = combined();
        Path copy = Files.createTempDirectory(temp, "copy-").resolve(c.declaration().exclusionsFile().getFileName());
        Files.copy(c.declaration().exclusionsFile(), copy);
        var elsewhere = withDeclarations(c.frb(), List.of(new ZeroPairExports.Declaration(
                c.declaration().exportId(), copy, c.declaration().expectedExclusionsSha256())));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), elsewhere))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
        var otherDigest = withDeclarations(c.frb(), List.of(new ZeroPairExports.Declaration(
                c.declaration().exportId(), c.declaration().exclusionsFile(), "0".repeat(64))));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), otherDigest))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
    }

    @Test void bindRefusesAnExclusionsFileChangedAfterAssembly() throws Exception {
        Combined c = combined();
        Path file = c.declaration().exclusionsFile();
        String original = Files.readString(file);
        Files.writeString(file, original + " ");
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), c.run(), c.frb()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining("Binding differs: zeroPair[");
    }

    @Test void bindRequiresTheRunsFrozenSpotCheckPlanForAZeroPairRun() throws Exception {
        Combined c = combined();
        Map<String, Path> without = new HashMap<>(c.run().manifests());
        without.remove(SPOT_PLAN);
        var runWithoutPlan = withManifests(c.run(), without);
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), runWithoutPlan, c.frb()))
                .isInstanceOf(InvalidFrbBundle.class)
                .hasMessage("Run spot-check plan required for a zero-pair export");
        Path other = Files.createTempDirectory(temp, "other-plan-").resolve("spot-plan.json");
        Files.writeString(other, SPOT_CHECK_PLAN_TEXT.replace("\"count\":1", "\"count\":2"));
        Map<String, Path> changed = new HashMap<>(c.run().manifests());
        changed.put(SPOT_PLAN, other);
        var runWithOtherPlan = withManifests(c.run(), changed);
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(c.assembled(), runWithOtherPlan, c.frb()))
                .isInstanceOf(InvalidFrbBundle.class)
                .hasMessage("Binding differs: " + planRole(c.declaration().exportId()));
    }

    @Test void workflowsNotCoveredByTheSealedAndZeroPairPartsAreRefusedByTheAssembler() throws Exception {
        Combined c = combined();
        var sealedOnly = new FrbBundleAssembler.Sources(List.of(c.aSources()), c.b());
        assertThatThrownBy(() -> FrbBundleAssembler.assemble(sealedOnly))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(LACK_FINDINGS);
    }

    @Test void aZeroPairPartOverlappingASealedWorkflowIsRefusedByTheAssembler() throws Exception {
        Combined c = combined();
        ZeroPairAssembly real = c.assembled().zeroPairs().getFirst();
        Set<String> overlapping = new TreeSet<>(real.workflows());
        overlapping.add(STEM);
        Map<String, ExpansionOutcomes.Finding> findings = new LinkedHashMap<>(real.findings());
        findings.put(STEM, real.findings().get(ZERO_WORKFLOW));
        ZeroPairAssembly overlap = new ZeroPairAssembly(real.facts(), real.digests(), findings,
                real.declaration(), overlapping);
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), List.of(overlap), c.assembled().classB(), c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageStartingWith(TWO_EXPORTS);
    }

    @Test void twoZeroPairPartsWithOneExportIdAreRefusedByTheAssembler() throws Exception {
        Combined c = combined();
        ZeroPairAssembly real = c.assembled().zeroPairs().getFirst();
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), List.of(real, real), c.assembled().classB(), c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageStartingWith("Duplicate zero-pair export");
    }

    @Test void aPartWhoseFindingsDifferFromItsWorkflowsIsRefusedByTheAssembler() throws Exception {
        Combined c = combined();
        ZeroPairAssembly real = c.assembled().zeroPairs().getFirst();
        ZeroPairAssembly lacking = new ZeroPairAssembly(real.facts(), real.digests(), Map.of(),
                real.declaration(), real.workflows());
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), List.of(lacking), c.assembled().classB(), c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageStartingWith("Zero-pair findings differ");
    }

    @Test void sourcesAcceptEmptySealedExportsOnlyWithAZeroPairAndRefuseNullZeroPairs() throws Exception {
        Combined c = combined();
        // ENG-25c-2b: empty sealed exports construct when a zero-pair source is present; the assembler (not the
        // sources) then refuses a part set that leaves the sealed workflow without findings.
        var classB = c.b();
        var zeroOnly = new FrbBundleAssembler.Sources(List.of(), classB, List.of(c.zero()));
        List<ClassASources> noSealed = List.of();
        List<ZeroPairSources> noZero = List.of();
        assertThatThrownBy(() -> FrbBundleAssembler.assemble(zeroOnly))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(LACK_FINDINGS);
        assertThatThrownBy(() -> new FrbBundleAssembler.Sources(noSealed, classB, noZero))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Complete class-A exports and class-B sources required");
        assertThatThrownBy(() -> new FrbBundleAssembler.Sources(List.of(c.aSources()), c.b(), null))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage("Zero-pair sources must not contain null");
        assertThat(new FrbBundleAssembler.Sources(List.of(c.aSources()), c.b()).zeroPairs()).isEmpty();
    }

    @Test void theZeroPairSourcesRefuseAClassBIdAnUncommittedIdAndAnIdWithoutAReferenceArm() throws Exception {
        Combined c = combined();
        ZeroPairExports.Declaration real = c.declaration();
        for (String id : List.of("CLASS_B_PRIMARY", "CLASS_B_RESERVE:" + TIP)) {
            ZeroPairSources source = zeroSources(c, new ZeroPairExports.Declaration(id, real.exclusionsFile(),
                    real.expectedExclusionsSha256()));
            assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(source))
                    .isInstanceOf(InvalidClassAAssembly.class).hasMessage(ZeroPairExports.NOT_SUPPORTED);
        }
        ZeroPairSources uncommitted = zeroSources(c, new ZeroPairExports.Declaration(
                "CLASS_A:" + c.paidArm + "-OTHER_ARM", real.exclusionsFile(), real.expectedExclusionsSha256()));
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(uncommitted))
                .isInstanceOf(InvalidClassAAssembly.class).hasMessage("Zero-pair export id is not committed in the freeze");
        ZeroPairSources noReference = zeroSources(c, new ZeroPairExports.Declaration(
                "CLASS_A:" + c.built().freshArm + "-OTHER_ARM", real.exclusionsFile(),
                real.expectedExclusionsSha256()));
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(noReference))
                .isInstanceOf(InvalidClassAAssembly.class)
                .hasMessage("Zero-pair export id must name exactly one frozen reference arm");
        ZeroPairSources notClassA = zeroSources(c, new ZeroPairExports.Declaration("NOT_AN_EXPORT_ID",
                real.exclusionsFile(), real.expectedExclusionsSha256()));
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(notClassA))
                .isInstanceOf(InvalidClassAAssembly.class).hasMessage("Zero-pair export id is not a class-A export id");
    }

    @Test void theZeroPairAssemblyRefusesAnExclusionsFileThatDiffersFromTheFrozenScopeOrItsDigest() throws Exception {
        Combined c = combined();
        ZeroPairExports.Declaration real = c.declaration();
        List<String> lines = Files.readAllLines(real.exclusionsFile());
        Path shorter = Files.createTempDirectory(temp, "shorter-").resolve(real.exclusionsFile().getFileName());
        Files.writeString(shorter, lines.getFirst() + NEWLINE);
        ZeroPairSources dropped = zeroSources(c, new ZeroPairExports.Declaration(real.exportId(), shorter,
                FreezeRecord.sha256(shorter)));
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(dropped))
                .isInstanceOf(InvalidClassAAssembly.class)
                .hasMessage("Zero-pair exclusions differ from the frozen reference-arm scope");
        ZeroPairSources digest = zeroSources(c, new ZeroPairExports.Declaration(real.exportId(),
                real.exclusionsFile(), "0".repeat(64)));
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(digest))
                .isInstanceOf(InvalidEvidence.class).hasMessage("Exclusions SHA-256 differs from expected hash");
        ZeroPairSources incomplete = new ZeroPairSources(c.run().freeze(), c.run().parameters(), null,
                c.run().manifests(), real);
        assertThatThrownBy(() -> ClassAEvidenceAssembler.assembleZeroPair(incomplete))
                .isInstanceOf(InvalidClassAAssembly.class).hasMessage("Complete zero-pair sources required");
    }

    private static ZeroPairSources zeroSources(Combined c, ZeroPairExports.Declaration declaration) {
        return new ZeroPairSources(c.run().freeze(), c.run().parameters(), c.run().mapping(), c.run().manifests(),
                declaration);
    }

    @Test void aSuppliedFindingOnAZeroPairPartIsCarriedIntoTheOutcomeMap() throws Exception {
        Combined c = combined();
        ZeroPairAssembly real = c.assembled().zeroPairs().getFirst();
        ExpansionOutcomes.Finding supplied = new ExpansionOutcomes.Finding(ZERO_WORKFLOW, NOT_TRIGGERED, true,
                "seam", null, false, Set.of(), List.of(), List.of(), List.of(), 0, 0, 120, false, false, false,
                null, "seam");
        ZeroPairAssembly seam = new ZeroPairAssembly(real.facts(), real.digests(),
                Map.of(ZERO_WORKFLOW, supplied), real.declaration(), real.workflows());
        var assembled = FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(), List.of(c.aSources()),
                List.of(seam), c.assembled().classB(), c.b());
        assertThat(assembled.expansionOutcomeByWorkflow()).containsEntry(ZERO_WORKFLOW, NOT_TRIGGERED)
                .containsEntry(STEM, NOT_TRIGGERED);
        assertThat(assembled.expansionFindings().get(ZERO_WORKFLOW).supplied()).isTrue();
    }

    @Test void theMergeClassifiesTheZeroPairRoleOnlyForItsOwnExportId() throws Exception {
        Combined c = combined();
        ZeroPairAssembly real = c.assembled().zeroPairs().getFirst();
        ZeroPairExports.Declaration renamed = new ZeroPairExports.Declaration("CLASS_A:SOMETHING-ELSE",
                real.declaration().exclusionsFile(), real.declaration().expectedExclusionsSha256());
        ZeroPairAssembly other = new ZeroPairAssembly(real.facts(), real.digests(), real.findings(), renamed,
                real.workflows());
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(c.assembled().classAAssemblies(),
                List.of(c.aSources()), List.of(other), c.assembled().classB(), c.b()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageStartingWith("Unclassified digest role: zeroPair[");
    }

    // ---- A4 (RouteClassificationInputs part) and A8: the operator flow ----

    @Test void routeInputsCompleteACompositionAndReturnTheZeroPairRouteToTheOwner() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        for (String id : scopeIds(c)) harness.classA().attestOperational("attest_" + id, ZERO_WORKFLOW, id);
        var built = RouteClassificationInputs.build(c.assembled(), c.run(), c.frb(), harness.routeLedgers(),
                c.owner(), null);
        var input = built.inputs().get(ROUTE);
        assertThat(built.notes().get(ROUTE).compositionFailure()).isNull();
        assertThat(built.notes().get(ROUTE).composed()).isTrue();
        assertThat(input.reviewCheck()).isNotNull();
        assertThat(input.expansionOutcomeByWorkflow()).containsOnlyKeys(STEM).doesNotContainKey(ZERO_WORKFLOW);
        assertThat(built.notes().get(ROUTE).operationalCauses().establishedCaseIds()).isEmpty();
        assertThat(built.notes().get(ROUTE).operationalCauses().unmatchedAttestationSubjects())
                .hasSize(scopeIds(c).size());
        var report = built.reports().get(ROUTE);
        assertThat(report.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(report.workflows().get(ZERO_WORKFLOW).unresolvedCaseIdsByCause())
                .containsEntry(MISSING, new TreeSet<>(scopeIds(c)));
        var classified = RouteClassificationInputs.classify(built).get(ROUTE);
        assertThat(classified.classification().name()).isEqualTo(OWNER_CLASSIFICATION);
        assertThat(classified.causes()).contains(MISSING, NOT_SUPPLIED).doesNotContain(UNATTRIBUTED);
        assertThat(classified.blocksProductionSwitch()).isTrue();
        assertThat(built.reports().values()).noneMatch(item ->
                item.verdict() == RouteVerdictCalculator.Verdict.PASS && item.workflows().containsKey(ZERO_WORKFLOW));
    }

    @Test void theOperatorRunsEndToEndOnThePartialZeroPairRun() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness));
        assertThat(outcome.failure()).as("failure").isNull();
        assertThat(outcome.failedStep()).isNull();
        assertThat(outcome.completedSteps()).containsExactlyElementsOf(ALL_STEPS);
        assertThat(outcome.report()).isEqualTo(c.run().report());
        assertThat(Files.exists(c.run().report())).isTrue();
        assertThat(outcome.assembled().zeroPairs()).hasSize(1);
        assertThat(outcome.classifications().get(ROUTE).classification().name()).isEqualTo(OWNER_CLASSIFICATION);
        assertThat(outcome.classifications().get(ROUTE).causes()).contains(MISSING, NOT_SUPPLIED)
                .doesNotContain(UNATTRIBUTED);
        assertThat(outcome.classifications().get(ROUTE).blocksProductionSwitch()).isTrue();
        var sealedRow = outcome.built().reports().get(ROUTE).workflows().get(STEM);
        assertThat(sealedRow.unresolvedCaseIdsByCause() == null
                || !sealedRow.unresolvedCaseIdsByCause().containsKey(MISSING)).isTrue();
        assertThat(outcome.decisions()).containsOnlyKeys(ROUTE);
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
        assertThat(report.path("classification").path(ROUTE).path("classification").asText())
                .isEqualTo(OWNER_CLASSIFICATION);
        assertThat(report.path("zeroPairExports")).hasSize(1);
        assertThat(report.path("zeroPairExports").get(0).path("frozenCaseIds")).extracting(JsonNode::asText)
                .containsExactlyElementsOf(scopeIds(c));
        assertThat(report.path("whollyExcludedGroups")).hasSize(1);
        assertThat(report.path("whollyExcludedGroups").get(0).path("workflow").asText()).isEqualTo(ZERO_WORKFLOW);
    }

    @Test void theOperatorRefusesADeclarationThatTheAssemblyDoesNotCarry() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        FrbOperator.Sources sources = operatorSources(harness);
        var frbWithout = withDeclarations(c.frb(), List.of());
        FrbOperator.Sources broken = new FrbOperator.Sources(sources.bundleSources(), sources.run(), frbWithout,
                sources.notedAnchorTextByAccessLog(), sources.ledgers(), sources.freshNotedHeadsByLockSha256(),
                sources.owner(), sources.costLedgers());
        FrbOperator.Outcome outcome = FrbOperator.run(broken);
        assertThat(outcome.failedStep()).isEqualTo(FrbOperator.Step.BIND);
        assertThat(outcome.failure()).contains(DECLARATIONS_DIFFER);
        assertThat(outcome.report()).isNull();
        assertThat(Files.exists(c.run().report())).isFalse();
    }

    @Test void theOperatorWithoutAnAssembledZeroPairPartFailsAtAssemble() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        FrbOperator.Sources sources = operatorSources(harness);
        FrbOperator.Sources sealedOnly = new FrbOperator.Sources(
                new FrbBundleAssembler.Sources(List.of(c.aSources()), c.b()), sources.run(), sources.frb(),
                sources.notedAnchorTextByAccessLog(), sources.ledgers(), sources.freshNotedHeadsByLockSha256(),
                sources.owner(), sources.costLedgers());
        FrbOperator.Outcome outcome = FrbOperator.run(sealedOnly);
        assertThat(outcome.failedStep()).isEqualTo(FrbOperator.Step.ASSEMBLE);
        assertThat(outcome.failure()).contains(LACK_FINDINGS);
        assertThat(outcome.report()).isNull();
    }

    @Test void theSwitchCheckReassemblesTheZeroPairPartAndRefusesAReassemblyWithoutIt() throws Exception {
        Combined c = combined();
        Harness harness = harness(c);
        FrbOperator.SwitchChecker withoutZeroPair = (route, report, input, run, frb, ledgers, heads, pending,
                options) -> ProductionSwitchEligibility.checkWithOptions(route, report, input, run, frb, ledgers,
                        heads, pending, new ProductionSwitchEligibility.SwitchOptions(options.costLedgers(),
                                options.recomputeReport(), options.requireOwnerAttestations(),
                                options.requireOperationalCostReview(),
                                new FrbBundleAssembler.Sources(List.of(c.aSources()), c.b()),
                                options.requireVerifiedAssertions(), options.costApproval()));
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(harness), ResultsPipeline::runFrb,
                withoutZeroPair);
        assertThat(outcome.failure()).as("failure").isNull();
        var decision = outcome.decisions().get(ROUTE);
        assertThat(decision.eligible()).isFalse();
        assertThat(decision.reasons()).contains(ProductionSwitchEligibility.EXPANSION_REASSEMBLY_FAILED,
                ProductionSwitchEligibility.SWITCH_ASSERTIONS_NOT_VERIFIED);
    }

    // ---- A6: every class-A case zero-pair, class B sealed (runFrb only; the assembler needs a sealed export) ----

    private static final String SCHEMA_FAILURE = ZeroPairFixtures.SCHEMA_FAILURE;
    private static final com.fasterxml.jackson.databind.ObjectMapper LINES =
            new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

    private record AllZeroPair(ZeroPairFixtures.Built built, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, List<ZeroPairExports.Declaration> declarations,
            ResultsPipeline.Result result) {}

    private static ClassABlindPacketExport.ArmSource armSource(ResultsPipeline.ArmFiles files) {
        RecheckReceipt rechecks = files.recheckReceipt() == null ? null : RecheckReceipt.read(files.recheckReceipt());
        return new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(files.receipt()), files.delivered(),
                rechecks, rechecks == null ? null : files.recheckDirectory());
    }

    /** The fresh arm fails the sealed class-A workflow's cases, so both class-A scopes are zero-pair. */
    private static void failFreshArmOnTheSealedWorkflow(ResultsPipeline.FrbRunInput run) throws Exception {
        ResultsPipeline.ArmFiles files = run.candidate();
        Stage1Receipt old = Stage1Receipt.read(files.receipt());
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        Map<String, String> replaced = new HashMap<>();
        for (Stage1Receipt.CaseRow row : old.cases()) {
            if (!STEM.equals(row.workflow())) {
                rows.add(row);
                continue;
            }
            String line = LINES.writeValueAsString(new DeliveredOutputs.Line(row.id(), STEM, old.arm(),
                    row.manifestRowSha256(), 0, CaseArmOutcome.State.FAILED, SCHEMA_FAILURE, null));
            replaced.put(row.id(), line);
            rows.add(new Stage1Receipt.CaseRow(row.id(), STEM, row.manifestRowSha256(),
                    CaseArmOutcome.State.FAILED, false, false, SCHEMA_FAILURE, java.math.BigDecimal.ZERO,
                    java.math.BigDecimal.ZERO, List.of(new Stage1Receipt.Signal(SCHEMA_FAILURE, 1, 1, 200)),
                    List.of("body"), FreezeRecord.sha256(line.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    null, null));
        }
        List<String> lines = new ArrayList<>();
        for (String line : Files.readAllLines(files.delivered())) {
            String id = IntegritySupport.JSON.readTree(line).path("caseId").asText();
            lines.add(replaced.getOrDefault(id, line));
        }
        Files.writeString(files.delivered(), String.join(NEWLINE, lines) + NEWLINE);
        new Stage1Receipt(old.head(), old.freezeSha256(), old.arm(), old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), old.caseSetSha256(), rows,
                old.triggers(), FreezeRecord.sha256(files.delivered())).write(files.receipt());
    }

    private AllZeroPair allZeroPair() throws Exception {
        ZeroPairFixtures.Built built = ZeroPairFixtures.build(temp, 2, 2, ZeroPairFixtures.FRESH_FAILS);
        ResultsPipeline.FrbRunInput run = built.run;
        String miniArm = Stage1Receipt.read(run.baselineMini().receipt()).arm();
        String miniId = "CLASS_A:" + miniArm + "-" + built.freshArm;
        ObjectNode freezeJson = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(run.freeze()));
        byte[] otherBytes = new byte[32];
        for (int index = 0; index < otherBytes.length; index++) otherBytes[index] = (byte) (index + 100);
        PlacementSecret miniSecret = new PlacementSecret(otherBytes);
        ((ObjectNode) freezeJson.get("placementCommitments")).put(miniId, miniSecret.commitment());
        Files.writeString(run.freeze(), freezeJson.toString());
        detached(run.freeze());
        restampReceipts(run);
        failFreshArmOnTheSealedWorkflow(run);
        Path out = Files.createTempDirectory(temp, "all-zero-pair-");
        ClassABlindPacketExport.Export miniExport = ClassABlindPacketExport.exportScoped(
                armSource(run.baselineMini()), armSource(run.candidate()), miniArm, built.freshArm,
                out.resolve("mini-packets"), out.resolve("mini-arm.jsonl"), run.freeze(),
                run.manifests().get(PRIMARY_MANIFEST), miniId, miniSecret);
        assertThat(miniExport.itemCount()).isZero();
        ClassABlindPacketExport.Export paidExport = built.export(Files.createDirectories(out.resolve("paid")));
        assertThat(paidExport.itemCount()).isZero();
        List<ZeroPairExports.Declaration> declarations = List.of(
                new ZeroPairExports.Declaration(miniId, miniExport.exclusions(), miniExport.exclusionsSha256()),
                built.declare(paidExport));

        AdjudicatedLoaded prior = built.base.frb().bundle().evidence();
        Set<String> sealedClassA = Set.of(CASE_ONE, CASE_TWO);
        Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>();
        prior.byCaseArm().forEach((identity, fact) -> {
            if (!sealedClassA.contains(identity.substring(0, identity.indexOf('\u0000')))) facts.put(identity, fact);
        });
        Set<String> excluded = new java.util.LinkedHashSet<>(prior.excludedCaseIds());
        Map<String, Integer> widths = new LinkedHashMap<>(prior.requestedQuestionsByCaseId());
        Map<String, String> reasons = new LinkedHashMap<>(prior.excludedReasons());
        for (String id : sealedClassA) {
            excluded.add(id);
            reasons.put(id, PlacementSidecar.MISSING_ARM_OUTPUT);
        }
        for (String id : built.ids) {
            excluded.add(id);
            widths.put(id, built.width);
            reasons.put(id, PlacementSidecar.MISSING_ARM_OUTPUT);
        }
        FrbEvidenceBundle bundle = new FrbEvidenceBundle(new AdjudicatedLoaded(facts, excluded, widths, reasons),
                widths, built.base.frb().bundle().reserveDrawnByWorkflow(), Set.of());
        ResultsPipeline.FrbInput prior2 = built.base.frb();
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(bundle, prior2.reserveRecordFile(),
                prior2.verification(), new ResultsPipeline.ProvenanceLogs(
                        List.of(prior2.provenance().primaries().getLast()), prior2.provenance().reserves(),
                        declarations));
        return new AllZeroPair(built, run, frb, declarations, ResultsPipeline.runFrb(run, frb));
    }

    private static FrbClassificationInput classificationInput() {
        return new FrbClassificationInput(Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), false, false,
                Set.of(), Map.of(), Map.of("safety", "1:" + "a".repeat(64)));
    }

    @Test void whenBothClassAExportsAreZeroPairEveryClassARouteReturnsToTheOwner() throws Exception {
        AllZeroPair run = allZeroPair();
        assertThat(run.result().routes()).containsOnlyKeys(ROUTE, FIXTURE_ROUTE);
        for (String route : List.of(ROUTE, FIXTURE_ROUTE)) {
            var report = run.result().routes().get(route);
            assertThat(report.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
            FrbClassification classified = DeadlineRule.classifyFrb(report, classificationInput());
            assertThat(classified.classification().name()).isEqualTo(OWNER_CLASSIFICATION);
            assertThat(classified.causes()).contains(MISSING, NOT_SUPPLIED).doesNotContain(UNATTRIBUTED);
        }
        assertThat(run.result().routes().get(ROUTE).workflows().get(STEM).unresolvedCaseIdsByCause())
                .containsEntry(MISSING, new TreeSet<>(List.of(CASE_ONE, CASE_TWO)));
        assertThat(run.result().routes().get(FIXTURE_ROUTE).workflows().get(ZERO_WORKFLOW)
                .unresolvedCaseIdsByCause()).containsEntry(MISSING, new TreeSet<>(run.built().ids));
        JsonNode report = IntegritySupport.JSON.readTree(run.run().report().toFile());
        assertThat(report.path("zeroPairExports")).hasSize(2);
        assertThat(report.path("whollyExcludedGroups")).extracting(node -> node.path("workflow").asText())
                .containsExactlyInAnyOrder(STEM, ZERO_WORKFLOW);
    }

    @Test void theClassBWorkflowRowEqualsAControlRunWithClassASealed() throws Exception {
        AllZeroPair run = allZeroPair();
        FrbPipelineTest control = new FrbPipelineTest();
        control.temp = Files.createTempDirectory(temp, "control-");
        FrbPipelineTest.Fixture sealed = control.fixture(false, 0);
        var controlResult = ResultsPipeline.runFrb(sealed.run(), sealed.frb());
        var controlRow = controlResult.routes().get(ROUTE).workflows().get(TIP);
        var zeroRow = run.result().routes().get(ROUTE).workflows().get(TIP);
        // Only the parameters digest differs: this run's frozen parameters add the zero-pair workflow.
        assertThat(zeroRow.parameterSha256()).isNotEqualTo(controlRow.parameterSha256());
        assertThat(zeroRow).usingRecursiveComparison().ignoringFields("parameterSha256").isEqualTo(controlRow);
        assertThat(controlResult.routes().get(ROUTE).workflows().get(STEM).unresolvedCaseIdsByCause() == null
                || !controlResult.routes().get(ROUTE).workflows().get(STEM).unresolvedCaseIdsByCause()
                        .containsKey(MISSING)).isTrue();
    }
}
