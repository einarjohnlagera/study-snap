package com.studysnap.backend.benchmark;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ENG-25c-2b (B7 and the sealed-run half of B8): both class-A exports zero-pair and class B SEALED, through
 * FrbOperator.run. The sealed class-B sources, anchors, ledger and review records are built here, by the harness
 * pattern of ZeroPairAssemblyTest (the key opening lives in this test class, never in WholeRunZeroPairFixtures).
 * The same run proves that the relaxations cannot be reached by a sealed run: an empty note map, empty ledgers and
 * an empty ledger set each refuse, and the class-B-only provenance of a whole run is refused when a reserve or
 * verification input is supplied beside it.
 */
class WholeRunZeroPairSealedClassBTest {
    private static final String NOTE = WholeRunZeroPairFixtures.NOTE;
    private static final String TEACHER = WholeRunZeroPairFixtures.TEACHER;
    private static final String TIP = WholeRunZeroPairFixtures.TIP;
    private static final String ROUTE = WholeRunZeroPairFixtures.ROUTE;
    private static final String OPENED = "2026-11-16T00:07:00Z";
    private static final String CREATED = "2026-11-16T00:07:00Z";
    private static final String GENESIS = "2026-11-16T00:05:00Z";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String ARM_KEY_FILE = "arm-key.jsonl";
    private static final String ASSEMBLER_ACCESS_LOG = "bundle-assembler-access.jsonl";
    private static final String PACKETS_NAME = "packets";
    private static final String SAFETY = "safety";
    private static final String DISPUTES = "disputes";
    private static final String REVIEWS = "reviews";
    private static final String OWNER = "owner";
    private static final String EVIDENCE = "a".repeat(64);
    private static final String OWNER_CLASSIFICATION = "RETURN_TO_OWNER";
    private static final String MISSING = "MISSING";
    private static final String NOT_SUPPLIED = "EXPANSION_OUTCOME_NOT_SUPPLIED";
    private static final String LEDGER_INTEGRITY = "LEDGER_INTEGRITY_FAILURE";
    private static final String LEDGER_MISSING = "LEDGER_NOT_SUPPLIED";
    private static final String EXPORTS_DIRECTORY = "exports";
    private static final String LEDGER_SET = "Ledger lock set differs from the provenance locks";
    private static final String MISSING_INPUT = "Missing FRB provenance input";
    private static final String CLASS_B_ONLY_RESERVES = "A zero-pair class-B declaration excludes reserve inputs and logs";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final List<FrbOperator.Step> ALL_STEPS = List.of(FrbOperator.Step.values());
    @TempDir Path temp;

    private record Sealed(WholeRunZeroPairFixtures.Built built, WholeRunZeroPairFixtures.Exports exports,
            ResultsPipeline.FrbInput frb, FrbBundleAssembler.Sources sources, FrbBundleAssembler.Assembled assembled,
            ResultsPipeline.PrimaryExport classBPrimary, ClassBSources classB) {
        ResultsPipeline.FrbRunInput run() { return built.run; }
    }

    private Sealed sealedRun() throws Exception {
        var built = WholeRunZeroPairFixtures.build(temp, new WholeRunZeroPairFixtures.Sizes(2, 2, 1), false, false,
                WholeRunZeroPairFixtures.FRESH_FAILS);
        var exports = built.export(Files.createDirectories(built.root.resolve(EXPORTS_DIRECTORY)));
        var run = built.run;
        ResultsPipeline.FrbInput prior = built.base.frb();
        ResultsPipeline.ReserveVerification verification = prior.verification();
        Path primaryRoot = verification.sealFile().getParent();
        ArmKeyAccess.OpenedKey primaryOpened = ArmKeyAccess.open(primaryRoot.resolve(ARM_KEY_FILE),
                verification.sealFile(), List.of(ArmKeyGateFixtures.binding(verification.primaryLockFile(),
                        verification.sealFile(), verification.scoresFile())), Set.of(LockRecord.Kind.PRIMARY),
                primaryRoot.resolve(ASSEMBLER_ACCESS_LOG), OPENED, "whole run sealed class b");
        ClassBExport primary = new ClassBExport(verification.packetDirectory(), verification.scoresFile(),
                SCORERS, primaryOpened);
        ClassBSources b = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), primary, Map.of(), prior.reserveRecordFile(),
                verification.sealFile(), verification.primaryLockFile());
        List<ZeroPairSources> zeros = new ArrayList<>();
        for (ZeroPairExports.Declaration declaration : exports.classADeclarations())
            zeros.add(new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(), run.manifests(),
                    declaration));
        var sources = new FrbBundleAssembler.Sources(List.of(), b, zeros);
        var assembled = FrbBundleAssembler.assemble(sources);
        ResultsPipeline.PrimaryExport classBPrimary = prior.provenance().primaries().getLast();
        var frb = new ResultsPipeline.FrbInput(assembled.bundle(), prior.reserveRecordFile(), verification,
                new ResultsPipeline.ProvenanceLogs(List.of(classBPrimary), Map.of(), exports.classADeclarations()));
        return new Sealed(built, exports, frb, sources, assembled, classBPrimary, b);
    }

    // ---- ledger helpers (copied from ZeroPairAssemblyTest) ----

    private record Ledger(PostLockContext context, SafetyFindingStore safety, EvidenceDisputeStore disputes,
            ReviewRecordStore reviews, FindingsLedger ledger) {
        String hash() { return context.verify().lockSha256(); }
        FindingsLedger.ExternalHeads heads() {
            return new FindingsLedger.ExternalHeads(external(safety.headSha256()),
                    external(disputes.headSha256()), external(reviews.headSha256()));
        }
        void complete(String id, FindingsLedger.ReviewSubject subject) {
            reviews.create(new ReviewRecord(id, CREATED, hash(), subject.kind(), subject.workflow(),
                    subject.subjectId(), ReviewRecord.Outcome.COMPLETE, OWNER, ReviewRecord.SignerRole.OWNER,
                    EVIDENCE));
        }
    }

    private static FindingsLedger.ExternalHead external(PostLockStoreIndex.Head head) {
        return new FindingsLedger.ExternalHead(head.seq(), head.sha256());
    }

    private Ledger ledgerFor(Sealed sealed) throws Exception {
        ResultsPipeline.PrimaryExport export = sealed.classBPrimary();
        PostLockContext context = new PostLockContext(export.lockFile(), export.findingsDirectory(),
                export.sealFile().getParent().resolve(PACKETS_NAME), export.sealFile(), sealed.run().parameters());
        Path root = Files.createTempDirectory(temp, "ledger-");
        Path safety = root.resolve(SAFETY);
        Path disputes = root.resolve(DISPUTES);
        Path reviews = root.resolve(REVIEWS);
        Ledger ledger = new Ledger(context, SafetyFindingStore.init(safety, context, GENESIS),
                EvidenceDisputeStore.init(disputes, context, GENESIS), ReviewRecordStore.init(reviews, context, GENESIS),
                new FindingsLedger(safety, disputes, reviews, context));
        ledger.complete("class_b_complete",
                new FindingsLedger.ReviewSubject(ReviewRecord.Kind.CLASS_B_WORKFLOW, TIP, TIP));
        List<String> workflows = List.of(NOTE, TEACHER, TIP);
        for (int index = 0; index < workflows.size(); index++)
            ledger.complete("no_veto_" + index,
                    new FindingsLedger.ReviewSubject(ReviewRecord.Kind.NO_VETO, workflows.get(index), ROUTE));
        return ledger;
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

    private static RouteClassificationInputs.OwnerFacts owner(Sealed sealed) {
        return sealed.built().owner();
    }

    private FrbOperator.Sources operatorSources(Sealed sealed, Ledger ledger) {
        return new FrbOperator.Sources(sealed.sources(), sealed.run(), sealed.frb(), notes(sealed.frb().provenance()),
                new RouteClassificationInputs.RouteLedgers(Map.of(ledger.hash(), ledger.ledger()),
                        Map.of(ledger.hash(), ledger.heads())),
                Map.of(ledger.hash(), ledger.heads()), owner(sealed), null);
    }

    // ---- B7 ----

    @Test void everyClassAExportZeroPairWithClassBSealedCompletesTheOperatorAndComposes() throws Exception {
        Sealed sealed = sealedRun();
        Ledger ledger = ledgerFor(sealed);
        FrbOperator.Outcome outcome = FrbOperator.run(operatorSources(sealed, ledger));
        assertThat(outcome.failure()).as("failure").isNull();
        assertThat(outcome.failedStep()).isNull();
        assertThat(outcome.completedSteps()).containsExactlyElementsOf(ALL_STEPS);
        assertThat(outcome.assembled().classAAssemblies()).isEmpty();
        assertThat(outcome.assembled().zeroPairs()).hasSize(2);
        assertThat(outcome.built().reports()).containsOnlyKeys(ROUTE);
        var notes = outcome.built().notes().get(ROUTE);
        assertThat(notes.composed()).isTrue();
        assertThat(notes.compositionFailure()).isNull();
        var classified = outcome.classifications().get(ROUTE);
        assertThat(classified.classification().name()).isEqualTo(OWNER_CLASSIFICATION);
        assertThat(classified.causes()).contains(MISSING, NOT_SUPPLIED).doesNotContain(LEDGER_INTEGRITY, LEDGER_MISSING);
        assertThat(classified.blocksProductionSwitch()).isTrue();
        assertThat(outcome.decisions().get(ROUTE).eligible()).isFalse();
        var report = outcome.built().reports().get(ROUTE);
        assertThat(report.workflows().get(NOTE).unresolvedCaseIdsByCause()).containsKey(MISSING);
        assertThat(report.workflows().get(TEACHER).unresolvedCaseIdsByCause()).containsKey(MISSING);
        // The class-B row equals the row of a control run with every export sealed (only the parameters digest
        // differs: this run's frozen parameters add the TEACHER_QUIZ workflow).
        FrbPipelineTest control = new FrbPipelineTest();
        control.temp = Files.createTempDirectory(temp, "control-");
        FrbPipelineTest.Fixture sealedControl = control.fixture(false, 0);
        var controlRow = ResultsPipeline.runFrb(sealedControl.run(), sealedControl.frb())
                .routes().get(ROUTE).workflows().get(TIP);
        var tipRow = report.workflows().get(TIP);
        assertThat(tipRow.parameterSha256()).isNotEqualTo(controlRow.parameterSha256());
        assertThat(tipRow).usingRecursiveComparison().ignoringFields("parameterSha256").isEqualTo(controlRow);
    }

    // ---- B8 (i), (ii), (iii), (vii), (viii): a sealed run cannot reach the relaxations ----

    @Test void aSealedRunWithAnEmptyNoteMapIsRefusedAtConstruction() throws Exception {
        Sealed sealed = sealedRun();
        Ledger ledger = ledgerFor(sealed);
        FrbOperator.Sources base = operatorSources(sealed, ledger);
        Map<Path, String> noNotes = Map.of();
        var bundleSources = base.bundleSources();
        var run = base.run();
        var frb = base.frb();
        var ledgers = base.ledgers();
        var heads = base.freshNotedHeadsByLockSha256();
        var owner = base.owner();
        assertThatThrownBy(() -> new FrbOperator.Sources(bundleSources, run, frb, noNotes, ledgers, heads, owner, null))
                .isInstanceOf(FrbOperator.InvalidOperatorInputs.class)
                .hasMessage("At least one noted anchor text is required");
    }

    @Test void aSealedRunWithEmptyLedgersAndHeadsIsRefusedAtConstruction() throws Exception {
        Sealed sealed = sealedRun();
        Ledger ledger = ledgerFor(sealed);
        FrbOperator.Sources base = operatorSources(sealed, ledger);
        var none = new RouteClassificationInputs.RouteLedgers(Map.of(), Map.of());
        Map<String, FindingsLedger.ExternalHeads> noHeads = Map.of();
        var bundleSources = base.bundleSources();
        var run = base.run();
        var frb = base.frb();
        var notes = base.notedAnchorTextByAccessLog();
        var owner = base.owner();
        assertThatThrownBy(() -> new FrbOperator.Sources(bundleSources, run, frb, notes, none, noHeads, owner, null))
                .isInstanceOf(FrbOperator.InvalidOperatorInputs.class)
                .hasMessage("Route ledgers are required when any lock exists");
    }

    @Test void theInputBuilderRefusesAnEmptyLedgerSetOnASealedRun() throws Exception {
        Sealed sealed = sealedRun();
        var none = new RouteClassificationInputs.RouteLedgers(Map.of(), Map.of());
        var assembled = sealed.assembled();
        var run = sealed.run();
        var frb = sealed.frb();
        var owner = owner(sealed);
        assertThatThrownBy(() -> RouteClassificationInputs.build(assembled, run, frb, none, owner, null))
                .isInstanceOf(RouteClassificationInputs.InvalidRouteInputs.class)
                .hasMessage(LEDGER_SET);
    }

    @Test void emptyPrimaryExportsWithClassADeclarationsOnlyAreRefusedEvenWithTheSealedRunsRecordAndVerification()
            throws Exception {
        Sealed sealed = sealedRun();
        var frb = new ResultsPipeline.FrbInput(sealed.assembled().bundle(), sealed.frb().reserveRecordFile(),
                sealed.frb().verification(), new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(),
                        sealed.exports().classADeclarations()));
        var run = sealed.run();
        assertThatThrownBy(() -> FrbProvenance.verify(run, frb))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessage(MISSING_INPUT);
    }

    // ---- B8 (v): a keyless run with one real ledger ----

    @Test void aKeylessRunWithOneLedgerFailsBuildInputsOnTheLockSet() throws Exception {
        Ledger ledger = ledgerFor(sealedRun());
        var built = WholeRunZeroPairFixtures.build(temp, new WholeRunZeroPairFixtures.Sizes(2, 2, 2), true, true,
                WholeRunZeroPairFixtures.FRESH_FAILS);
        var exports = built.export(Files.createDirectories(built.root.resolve(EXPORTS_DIRECTORY)));
        FrbOperator.Sources base = built.operatorSources(exports);
        var ledgers = new RouteClassificationInputs.RouteLedgers(Map.of(ledger.hash(), ledger.ledger()),
                Map.of(ledger.hash(), ledger.heads()));
        var withLedger = new FrbOperator.Sources(base.bundleSources(), base.run(), base.frb(), Map.of(), ledgers,
                Map.of(ledger.hash(), ledger.heads()), base.owner(), null);
        FrbOperator.Outcome outcome = FrbOperator.run(withLedger);
        assertThat(outcome.failedStep()).isEqualTo(FrbOperator.Step.BUILD_INPUTS);
        assertThat(outcome.failure()).contains("InvalidRouteInputs", LEDGER_SET);
        assertThat(outcome.completedSteps()).containsExactly(FrbOperator.Step.ANCHORS, FrbOperator.Step.ASSEMBLE,
                FrbOperator.Step.BIND);
        assertThat(outcome.report()).isNull();
    }

    @Test void aClassBDeclarationBesideARunReserveInputIsRefusedByTheClassBPrimaryBranch() throws Exception {
        var built = WholeRunZeroPairFixtures.build(temp, new WholeRunZeroPairFixtures.Sizes(2, 2, 1), true, false,
                WholeRunZeroPairFixtures.FRESH_FAILS);
        var exports = built.export(Files.createDirectories(built.root.resolve(EXPORTS_DIRECTORY)));
        var assembled = FrbBundleAssembler.assemble(built.bundleSources(exports));
        var run = built.run;
        ResultsPipeline.ArmFiles files = run.baseline41();
        Map<String, ResultsPipeline.ReserveArms> reserves = new HashMap<>();
        reserves.put(TIP, new ResultsPipeline.ReserveArms(files, files));
        var withReserve = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(),
                run.mapping(), run.manifests(), run.baselineMini(), run.baseline41(), run.candidate(), reserves,
                run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                run.synthetic());
        var frb = built.frb(exports, assembled.bundle());
        assertThatThrownBy(() -> FrbProvenance.verify(withReserve, frb))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessage(CLASS_B_ONLY_RESERVES);
    }
}
