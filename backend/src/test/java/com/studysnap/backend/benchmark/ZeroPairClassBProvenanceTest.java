package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ENG-25c-2a B3: the provenance branch for a declared zero-pair class-B primary and every refusal inside it. */
class ZeroPairClassBProvenanceTest {
    private static final String WORKFLOW = ZeroPairClassBFixtures.WORKFLOW;
    private static final String RECORD_OR_VERIFICATION = "excludes a reserve record or verification input";
    private static final String RESERVE_INPUTS = "excludes reserve inputs and logs";
    private static final String NO_RESERVE = "draws no reserve";
    private static final String CLASS_B_LOCK = "excludes a primary lock carrying a class-B workflow";
    private static final String PAIRED = "usable output on both arms";
    private static final String MISSING_INPUT = "Missing FRB provenance input";
    @TempDir Path temp;

    private record Ready(ZeroPairClassBFixtures.Built built, ZeroPairExports.Declaration declaration) {
        ResultsPipeline.FrbInput frb() { return frb(built.bundle(), List.of(declaration)); }
        ResultsPipeline.FrbInput frb(FrbEvidenceBundle bundle, List<ZeroPairExports.Declaration> declarations) {
            return built.frb(bundle, declarations, Map.of());
        }
        FrbProvenance.Verified verify() { return FrbProvenance.verify(built.run, frb()); }
    }

    private Ready ready(int cases) throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, cases, ZeroPairClassBFixtures.FRESH_FAILS);
        return new Ready(built, built.declare(built.export(built.root.resolve("out"))));
    }

    private static void refused(ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb, String message) {
        assertThatThrownBy(() -> FrbProvenance.verify(run, frb)).isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessageContaining(message);
    }

    @Test void theDeclarationVerifiesWithNoRecordMinimumFromClassAAndRecomputedDecisions() throws Exception {
        Ready ready = ready(3);
        FrbProvenance.Verified verified = ready.verify();
        assertThat(verified.record()).isNull();
        assertThat(verified.minimumPrimaryOpen()).isNotNull();
        assertThat(verified.decisions()).containsExactlyElementsOf(
                ReserveDecisionRecord.zeroPairDecisions(Set.of(WORKFLOW)));
        assertThat(verified.decisions()).singleElement().satisfies(decision -> {
            assertThat(decision.primaryPairs()).isZero();
            assertThat(decision.reserveDrawn()).isFalse();
            assertThat(decision.primaryUnresolved()).isTrue();
            assertThat(decision.pairDigestSha256()).isEqualTo(FreezeRecord.sha256(new byte[0]));
        });
        assertThat(verified.zeroPairs()).singleElement().satisfies(item ->
                assertThat(item.exportId()).isEqualTo(ZeroPairClassBFixtures.EXPORT_ID));
        assertThat(verified.hashes()).containsKey("zeroPair[CLASS_B_PRIMARY].exclusions")
                .doesNotContainKeys("reserveDecisionRecord", "classBPrimaryScores");
    }

    @Test void aReserveRecordSuppliedBesideTheDeclarationIsRefused() throws Exception {
        Ready ready = ready(2);
        var frb = new ResultsPipeline.FrbInput(ready.built().bundle(), ready.built().base.frb().reserveRecordFile(),
                null, ready.frb().provenance(), Map.of());
        refused(ready.built().run, frb, RECORD_OR_VERIFICATION);
    }

    @Test void aVerificationSuppliedBesideTheDeclarationIsRefused() throws Exception {
        Ready ready = ready(2);
        var frb = new ResultsPipeline.FrbInput(ready.built().bundle(), null,
                ready.built().base.frb().verification(), ready.frb().provenance(), Map.of());
        refused(ready.built().run, frb, RECORD_OR_VERIFICATION);
    }

    @Test void aReserveInputInTheRunIsRefused() throws Exception {
        Ready ready = ready(2);
        var run = ready.built().run;
        var withReserve = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(),
                run.mapping(), run.manifests(), run.baselineMini(), run.baseline41(), run.candidate(),
                Map.of(WORKFLOW, new ResultsPipeline.ReserveArms(run.baseline41(), run.candidate())),
                run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                run.synthetic());
        refused(withReserve, ready.frb(), RESERVE_INPUTS);
    }

    @Test void aReserveLogInTheProvenanceIsRefusedByTheDeclaredBranch() throws Exception {
        Ready ready = ready(2);
        var logs = ready.frb().provenance();
        // A reserve export with a loadable seal passes verifyPlacement, so the declared branch itself refuses it.
        Path seal = logs.primaries().getFirst().sealFile();
        var export = new ResultsPipeline.ReserveExport(WORKFLOW, null, seal, null, null, null, null, null, null,
                null, null);
        var frb = new ResultsPipeline.FrbInput(ready.built().bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(logs.primaries(), Map.of(WORKFLOW, export), logs.zeroPairs()),
                Map.of());
        refused(ready.built().run, frb, RESERVE_INPUTS);
    }

    @Test void anIncompleteReserveExportIsRefusedByThePlacementCheckBeforeTheDeclaredBranch() throws Exception {
        Ready ready = ready(2);
        var logs = ready.frb().provenance();
        var export = new ResultsPipeline.ReserveExport(WORKFLOW, null, null, null, null, null, null, null, null,
                null, null);
        var frb = new ResultsPipeline.FrbInput(ready.built().bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(logs.primaries(), Map.of(WORKFLOW, export), logs.zeroPairs()),
                Map.of());
        refused(ready.built().run, frb, "Incomplete reserve export");
    }

    @Test void aBundleThatDrawsAReserveForAnyWorkflowIsRefused() throws Exception {
        Ready ready = ready(2);
        FrbEvidenceBundle bundle = ready.built().bundle();
        var drawn = new FrbEvidenceBundle(bundle.evidence(), bundle.requestedQuestionsByCaseId(),
                Map.of(WORKFLOW, true), Set.of());
        refused(ready.built().run, ready.frb(drawn, List.of(ready.declaration())), NO_RESERVE);
    }

    @Test void aBundleThatAwaitsAReserveIsRefused() throws Exception {
        Ready ready = ready(2);
        FrbEvidenceBundle bundle = ready.built().bundle();
        var awaiting = new FrbEvidenceBundle(bundle.evidence(), bundle.requestedQuestionsByCaseId(),
                Map.of(WORKFLOW, false), Set.of(WORKFLOW));
        refused(ready.built().run, ready.frb(awaiting, List.of(ready.declaration())), NO_RESERVE);
    }

    @Test void aSuppliedPrimaryLockCarryingTheClassBStemIsRefused() throws Exception {
        Ready ready = ready(2);
        var logs = ready.frb().provenance();
        List<ResultsPipeline.PrimaryExport> primaries = new ArrayList<>(logs.primaries());
        primaries.add(ready.built().baseClassBPrimary());
        var frb = new ResultsPipeline.FrbInput(ready.built().bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(primaries, Map.of(), logs.zeroPairs()), Map.of());
        refused(ready.built().run, frb, CLASS_B_LOCK);
    }

    @Test void aFixtureUsableOnBothArmsIsRefusedByTheVerifierNotOnlyByTheFraudGuard() throws Exception {
        Ready ready = ready(3);
        ready.built().apply((fresh, index) -> fresh && index != 0 ? ZeroPairClassBFixtures.Kind.FAILED
                : ZeroPairClassBFixtures.Kind.GOOD);
        refused(ready.built().run, ready.frb(), PAIRED);
    }

    @Test void aClassBWithNoDeclarationAndNoRecordIsRefused() throws Exception {
        Ready ready = ready(2);
        refused(ready.built().run, ready.frb(ready.built().bundle(), List.of()), MISSING_INPUT);
    }

    @Test void aDeclarationNamedForAnotherExportIsNotAClassBDeclaration() throws Exception {
        Ready ready = ready(2);
        var other = new ZeroPairExports.Declaration("CLASS_B_RESERVE:" + WORKFLOW,
                ready.declaration().exclusionsFile(), ready.declaration().expectedExclusionsSha256());
        refused(ready.built().run, ready.frb(ready.built().bundle(), List.of(other)), MISSING_INPUT);
    }

    @Test void aWrongDigestIsRefusedBeforeAnyRelaxationApplies() throws Exception {
        Ready ready = ready(2);
        var wrong = new ZeroPairExports.Declaration(ZeroPairClassBFixtures.EXPORT_ID,
                ready.declaration().exclusionsFile(), "0".repeat(64));
        refused(ready.built().run, ready.frb(ready.built().bundle(), List.of(wrong)), "hash differs");
    }
}
