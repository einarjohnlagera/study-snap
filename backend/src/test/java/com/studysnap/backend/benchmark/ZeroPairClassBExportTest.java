package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ENG-25c-2a B1 and B3: the class-B primary zero-pair export and its key-free verification. */
class ZeroPairClassBExportTest {
    private static final String DIFFERS = "differ from the re-selected scope and arms";
    private static final String PAIRED = "usable output on both arms";
    @TempDir Path temp;

    private record Ready(ZeroPairClassBFixtures.Built built, ClassBBlindPacketExport.ScopedExport exported,
                          ZeroPairExports.Declaration declaration, FrbEvidenceBundle bundle) {
        ZeroPairExports.Verified verify() { return ZeroPairExports.verify(built.run, declaration, bundle, Set.of()); }
    }

    private Ready ready(int cases) throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, cases, ZeroPairClassBFixtures.FRESH_FAILS);
        var exported = built.export(built.root.resolve("out"));
        return new Ready(built, exported, built.declare(exported), built.bundle());
    }

    private static void refused(Ready ready, String message) {
        assertThatThrownBy(ready::verify).isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessageContaining(message);
    }

    @Test void anExportWithNoPairedFixtureWritesOnlyTheExclusionsAndItsHash() throws Exception {
        Ready ready = ready(3);
        Path out = ready.built().root.resolve("out");
        assertThat(ready.exported().export().manifest()).isEmpty();
        assertThat(ready.exported().export().armKey()).isEmpty();
        assertThat(Files.isRegularFile(ready.exported().exclusionsFile())).isTrue();
        assertThat(Files.isRegularFile(IntegritySupport.detached(ready.exported().exclusionsFile()))).isTrue();
        assertThat(Files.exists(out.resolve("arm.jsonl"))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(out.resolve("arm.jsonl")))).isFalse();
        assertThat(Files.exists(out.resolve("packets"))).isFalse();
        assertThat(ready.exported().excludedArmsByCaseId().keySet()).containsExactlyInAnyOrderElementsOf(ready.built().ids);
    }

    @Test void aZeroPairExportIsAcceptedWithItsScopeReasonsAndDigest() throws Exception {
        Ready ready = ready(3);
        ZeroPairExports.Verified verified = ready.verify();
        assertThat(verified.exportId()).isEqualTo(ZeroPairClassBFixtures.EXPORT_ID);
        assertThat(verified.scopeIds()).containsExactlyElementsOf(ZeroPairClassBFixtures.sorted(ready.built().ids));
        assertThat(verified.reasons()).containsOnlyKeys(ready.built().ids)
                .containsValue(PlacementSidecar.MISSING_ARM_OUTPUT);
        assertThat(verified.exclusionsSha256()).isEqualTo(ready.exported().exclusionsSha256());
    }

    @Test void aFixtureNowPairedOnBothArmsIsRefused() throws Exception {
        Ready ready = ready(3);
        ready.built().apply((fresh, index) -> fresh && index != 0 ? ZeroPairClassBFixtures.Kind.FAILED
                : ZeroPairClassBFixtures.Kind.GOOD);
        refused(ready, PAIRED);
    }

    private static FrbEvidenceBundle withEvidence(FrbEvidenceBundle bundle, AdjudicatedLoaded evidence) {
        return new FrbEvidenceBundle(evidence, bundle.requestedQuestionsByCaseId(),
                bundle.reserveDrawnByWorkflow(), bundle.workflowsAwaitingReserve());
    }

    @Test void aBundleThatScoresAScopeCaseIsRefused() throws Exception {
        Ready ready = ready(2);
        AdjudicatedLoaded prior = ready.bundle().evidence();
        AdjudicatedFacts fact = ready.built().base.frb().bundle().evidence().byCaseArm().values().iterator().next();
        Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>(prior.byCaseArm());
        facts.put(ready.built().ids.getFirst() + "\u0000arm", fact);
        var forged = new ZeroPairExports.Declaration(ready.declaration().exportId(), ready.declaration().exclusionsFile(),
                ready.declaration().expectedExclusionsSha256());
        var bundle = withEvidence(ready.bundle(), new AdjudicatedLoaded(facts, prior.excludedCaseIds(),
                prior.requestedQuestionsByCaseId(), prior.excludedReasons()));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, forged, bundle, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining("has a scored fact");
    }

    @Test void aBundleThatOmitsAScopeCaseFromItsExcludedCasesIsRefused() throws Exception {
        Ready ready = ready(2);
        AdjudicatedLoaded prior = ready.bundle().evidence();
        Set<String> excluded = new LinkedHashSet<>(prior.excludedCaseIds());
        excluded.remove(ready.built().ids.getFirst());
        Map<String, String> reasons = new LinkedHashMap<>(prior.excludedReasons());
        reasons.remove(ready.built().ids.getFirst());
        var bundle = withEvidence(ready.bundle(), new AdjudicatedLoaded(prior.byCaseArm(), excluded,
                prior.requestedQuestionsByCaseId(), reasons));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), bundle, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining("omitted from the bundle");
    }

    @Test void aBundleReasonOrWidthThatDiffersIsRefused() throws Exception {
        Ready ready = ready(2);
        AdjudicatedLoaded prior = ready.bundle().evidence();
        Map<String, String> reasons = new LinkedHashMap<>(prior.excludedReasons());
        reasons.put(ready.built().ids.getFirst(), "SHORT_DELIVERY");
        var reason = withEvidence(ready.bundle(), new AdjudicatedLoaded(prior.byCaseArm(), prior.excludedCaseIds(),
                prior.requestedQuestionsByCaseId(), reasons));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), reason, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining("reason differs");
        Map<String, Integer> widths = new LinkedHashMap<>(prior.requestedQuestionsByCaseId());
        widths.put(ready.built().ids.getFirst(), 2);
        var width = withEvidence(ready.bundle(), new AdjudicatedLoaded(prior.byCaseArm(), prior.excludedCaseIds(),
                widths, prior.excludedReasons()));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), width, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining("width differs");
    }

    @Test void theExportIdBeingAlsoASealedExportIsRefused() throws Exception {
        Ready ready = ready(2);
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), ready.bundle(),
                Set.of("CLASS_B_PRIMARY")))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining("also a sealed export");
    }

    @Test void aSealedArtifactBesideTheDeclaredFileIsRefused() throws Exception {
        Ready ready = ready(2);
        Path file = ready.declaration().exclusionsFile();
        Files.writeString(file.resolveSibling("arm.jsonl"), "x");
        refused(ready, "sealed-export artifact exists");
    }
}
