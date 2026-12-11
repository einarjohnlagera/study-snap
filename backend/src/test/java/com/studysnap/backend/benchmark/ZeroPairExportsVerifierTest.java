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

/**
 * ENG-25c-1a: the key-free verifier re-selects over the run's own arm files and refuses a stale or forged file.
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks,
 * anchors, ledgers, opens, R28 and audits use S_r. Z_r requires sealed CLASS_B_PRIMARY; a zero-pair
 * primary refuses every reserve declaration.
 */
class ZeroPairExportsVerifierTest {
    private static final String PAIRED = "usable output on both arms";
    private static final String HASH_DIFFERS = "hash differs";
    private static final String SEALED = "also a sealed export";
    private static final String ARM_FILE = "arm.jsonl";
    private static final String BESIDE = "sealed-export artifact exists";
    private static final String ZERO = "0".repeat(64);
    @TempDir Path temp;

    private record Ready(ZeroPairFixtures.Built built, ClassABlindPacketExport.Export exported,
                          ZeroPairExports.Declaration declaration, FrbEvidenceBundle bundle) {
        ZeroPairExports.Verified verify() { return ZeroPairExports.verify(built.run, declaration, bundle, Set.of()); }
    }

    private Ready ready(int cases) throws Exception {
        var built = ZeroPairFixtures.build(temp, cases, 2, ZeroPairFixtures.FRESH_FAILS);
        var exported = built.export(built.root.resolve("out"));
        return new Ready(built, exported, built.declare(exported), built.bundle(built.missingReasons()));
    }

    private static void refused(Ready ready, String message) {
        assertThatThrownBy(ready::verify).isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessageContaining(message);
    }

    @Test void aZeroPairExportIsAcceptedWithItsScopeReasonsAndDigest() throws Exception {
        Ready ready = ready(3);
        ZeroPairExports.Verified verified = ready.verify();
        assertThat(verified.exportId()).isEqualTo(ready.built().exportId);
        assertThat(verified.scopeIds()).containsExactlyElementsOf(ready.built().ids);
        assertThat(verified.reasons()).containsOnlyKeys(ready.built().ids)
                .containsValue(PlacementSidecar.MISSING_ARM_OUTPUT);
        assertThat(verified.exclusionsSha256()).isEqualTo(ready.exported().exclusionsSha256());
    }

    @Test void aScopeCaseThatIsNowPairedOnBothArmsIsRefused() throws Exception {
        Ready ready = ready(3);
        ready.built().apply((fresh, index) -> fresh && index != 0 ? ZeroPairFixtures.Kind.FAILED
                : ZeroPairFixtures.Kind.GOOD);
        refused(ready, PAIRED);
    }

    @Test void aCasePairedOnlyThroughARecheckIsRefused() throws Exception {
        Ready ready = ready(2);
        ready.built().apply((fresh, index) -> fresh ? index == 0 ? ZeroPairFixtures.Kind.RECHECKED
                : ZeroPairFixtures.Kind.FAILED : ZeroPairFixtures.Kind.GOOD);
        assertThat(ready.built().run.candidate().recheckReceipt()).isNotNull();
        refused(ready, PAIRED);
    }

    @Test void aDifferingReasonIsRefusedEvenWithAMatchingDigest() throws Exception {
        Ready ready = ready(2);
        Path forged = Files.createDirectories(ready.built().root.resolve("forged")).resolve("arm.jsonl.exclusions.jsonl");
        Files.writeString(forged, Files.readString(ready.exported().exclusions())
                .replaceFirst(PlacementSidecar.MISSING_ARM_OUTPUT, "SHORT_DELIVERY"));
        var declaration = new ZeroPairExports.Declaration(ready.built().exportId, forged, FreezeRecord.sha256(forged));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, declaration, ready.bundle(), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessageContaining("differ from the re-selected scope and reasons");
    }

    @Test void aFileMissingAScopeCaseIsRefused() throws Exception {
        Ready ready = ready(2);
        Path forged = Files.createDirectories(ready.built().root.resolve("short")).resolve("arm.jsonl.exclusions.jsonl");
        Files.writeString(forged, Files.readAllLines(ready.exported().exclusions()).getFirst() + "\n");
        var declaration = new ZeroPairExports.Declaration(ready.built().exportId, forged, FreezeRecord.sha256(forged));
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, declaration, ready.bundle(), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessageContaining("differ from the re-selected scope and reasons");
    }

    @Test void aDigestThatDiffersFromTheFileIsRefusedBeforeAnythingElse() throws Exception {
        Ready ready = ready(2);
        var wrong = new ZeroPairExports.Declaration(ready.built().exportId, ready.exported().exclusions(), ZERO);
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, wrong, ready.bundle(), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining(HASH_DIFFERS);
        Files.writeString(ready.exported().exclusions(), Files.readString(ready.exported().exclusions()) + " ");
        refused(ready, HASH_DIFFERS);
    }

    @Test void anIdOnASuppliedSealIsRefused() throws Exception {
        Ready ready = ready(2);
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), ready.bundle(),
                Set.of(ready.built().exportId)))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining(SEALED);
        assertThat(ZeroPairExports.verify(ready.built().run, ready.declaration(), ready.bundle(),
                Set.of("CLASS_A:OTHER-EXPORT"))).isNotNull();
    }

    @Test void aDifferentNewArmOrTwoReferenceArmsOrAnUncommittedOrderIsRefused() throws Exception {
        Ready ready = ready(2);
        String reference = ZeroPairFixtures.REFERENCE_ARM;
        Path file = ready.exported().exclusions();
        String digest = ready.exported().exclusionsSha256();
        for (var item : Map.of(
                "CLASS_A:" + reference + "-OTHER_ARM", "new arm differs",
                "CLASS_A:" + reference + "-BASELINE_MINI", "exactly one frozen reference arm",
                "CLASS_A:OTHER_ONE-OTHER_TWO", "exactly one frozen reference arm",
                "CLASS_A:" + ready.built().freshArm + "-" + reference, "not committed in the freeze",
                "NOT_AN_ID", "not a class-A export id").entrySet()) {
            var declaration = new ZeroPairExports.Declaration(item.getKey(), file, digest);
            assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, declaration, ready.bundle(), Set.of()))
                    .as(item.getKey()).isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                    .hasMessageContaining(item.getValue());
        }
    }

    @Test void classBReserveIdIsRefusedWhenWorkflowIsNotDrawn() throws Exception {
        Ready ready = ready(2);
        for (String id : List.of("CLASS_B_RESERVE:STUDY_TIP")) {
            var declaration = new ZeroPairExports.Declaration(id, ready.exported().exclusions(),
                    ready.exported().exclusionsSha256());
            assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, declaration, ready.bundle(), Set.of()))
                    .as(id).isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                    .hasMessage("Zero-pair reserve workflow is not drawn: STUDY_TIP");
        }
    }

    @Test void aScopeCaseWithAFactOrOmittedOrDifferingInTheBundleIsRefused() throws Exception {
        Ready ready = ready(2);
        AdjudicatedLoaded prior = ready.bundle().evidence();
        String first = ready.built().ids.getFirst();
        Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>(prior.byCaseArm());
        facts.put(first + "\u0000" + ready.built().freshArm, new AdjudicatedFacts(1, 0, 0, 0, 0, 0, 0, 0, null));
        withEvidence(ready, new AdjudicatedLoaded(facts, prior.excludedCaseIds(),
                prior.requestedQuestionsByCaseId(), prior.excludedReasons()), "has a scored fact");

        Set<String> without = new LinkedHashSet<>(prior.excludedCaseIds());
        without.remove(first);
        Map<String, String> reasons = new LinkedHashMap<>(prior.excludedReasons());
        reasons.remove(first);
        withEvidence(ready, new AdjudicatedLoaded(prior.byCaseArm(), without,
                prior.requestedQuestionsByCaseId(), reasons), "omitted from the bundle");

        Map<String, String> other = new LinkedHashMap<>(prior.excludedReasons());
        other.put(first, "SHORT_DELIVERY");
        withEvidence(ready, new AdjudicatedLoaded(prior.byCaseArm(), prior.excludedCaseIds(),
                prior.requestedQuestionsByCaseId(), other), "reason differs in the bundle");

        Map<String, Integer> widths = new LinkedHashMap<>(prior.requestedQuestionsByCaseId());
        widths.put(first, widths.get(first) + 1);
        withEvidence(ready, new AdjudicatedLoaded(prior.byCaseArm(), prior.excludedCaseIds(), widths,
                prior.excludedReasons()), "width differs in the bundle");
    }

    private static void withEvidence(Ready ready, AdjudicatedLoaded evidence, String message) {
        var bundle = new FrbEvidenceBundle(evidence, evidence.requestedQuestionsByCaseId(),
                ready.bundle().reserveDrawnByWorkflow(), Set.of());
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, ready.declaration(), bundle, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining(message);
    }

    @Test void aKeySidecarOrLeakReportBesideTheExclusionsFileIsRefused() throws Exception {
        Ready ready = ready(2);
        Path armFile = ready.exported().exclusions().resolveSibling(ARM_FILE);
        for (Path artifact : List.of(armFile, PlacementSidecar.beside(armFile), BlindLeakRules.reportPath(armFile))) {
            Files.writeString(artifact, "present");
            refused(ready, BESIDE);
            Files.delete(artifact);
        }
        assertThat(ready.verify()).isNotNull();
    }

    @Test void aFileThatIsNotNamedAsAnExclusionsFileIsRefused() throws Exception {
        Ready ready = ready(2);
        Path renamed = ready.exported().exclusions().resolveSibling("renamed.jsonl");
        Files.copy(ready.exported().exclusions(), renamed);
        var declaration = new ZeroPairExports.Declaration(ready.built().exportId, renamed,
                ready.exported().exclusionsSha256());
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.built().run, declaration, ready.bundle(), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessageContaining("not a class-A exclusions file");
    }

    @Test void aReceiptFromAnotherFreezeIsRefused() throws Exception {
        Ready ready = ready(2);
        Stage1Receipt receipt = Stage1Receipt.read(ready.built().run.baseline41().receipt());
        new Stage1Receipt(receipt.head(), "f".repeat(64), receipt.arm(), receipt.model(), receipt.stage(),
                receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(), receipt.unreconciled(),
                receipt.caseSetSha256(), receipt.cases(), receipt.triggers(), receipt.deliveredOutputsFileSha256())
                .write(ready.built().run.baseline41().receipt());
        refused(ready, "differ from the run's freeze or arms");
    }

    @Test void provenanceVerifiesEveryDeclarationRecordsItsDigestAndRefusesADuplicate() throws Exception {
        Ready ready = ready(2);
        Map<String, String> hashes = new LinkedHashMap<>();
        List<ZeroPairExports.Verified> verified = FrbProvenance.verifyZeroPairs(ready.built().run,
                ready.bundle(), List.of(ready.declaration()), List.of(), hashes);
        assertThat(verified).hasSize(1);
        assertThat(hashes).containsEntry("zeroPair[" + ready.built().exportId + "].exclusions",
                ready.exported().exclusionsSha256());
        assertThatThrownBy(() -> FrbProvenance.verifyZeroPairs(ready.built().run, ready.bundle(),
                List.of(ready.declaration(), ready.declaration()), List.of(), new LinkedHashMap<>()))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessageContaining("Duplicate zero-pair");
    }

    @Test void provenanceCollectsSealedIdsFromTheSuppliedSeals() throws Exception {
        Ready ready = ready(2);
        ArmKeySeal.Seal sealed = new ArmKeySeal.Seal("a".repeat(64), ARM_FILE, 1L, List.of(), "2026-11-16T00:00:00Z",
                "b".repeat(64), "c".repeat(64), ready.built().exportId);
        ArmKeySeal.Seal other = new ArmKeySeal.Seal("a".repeat(64), ARM_FILE, 1L, List.of(), "2026-11-16T00:00:00Z",
                "b".repeat(64), "c".repeat(64), "CLASS_A:OTHER_ONE-OTHER_TWO");
        ArmKeySeal.Seal legacy = new ArmKeySeal.Seal("a".repeat(64), ARM_FILE, 1L, List.of(), "2026-11-16T00:00:00Z");
        assertThat(FrbProvenance.verifyZeroPairs(ready.built().run, ready.bundle(),
                List.of(ready.declaration()), List.of(other, legacy), new LinkedHashMap<>())).hasSize(1);
        assertThatThrownBy(() -> FrbProvenance.verifyZeroPairs(ready.built().run, ready.bundle(),
                List.of(ready.declaration()), List.of(other, sealed), new LinkedHashMap<>()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessageContaining(SEALED);
    }
}
