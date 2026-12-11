package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks,
 * anchors, ledgers, opens, R28 and audits use S_r. Z_r requires sealed CLASS_B_PRIMARY; a zero-pair
 * primary refuses every reserve declaration.
 */
class ZeroPairReserveVerifyTest {
    private static final String WORKFLOW = ZeroPairReserveFixtures.WORKFLOW;
    private static final String ID = ZeroPairReserveFixtures.ID;
    private static final String DIGEST_DIFFERS = "Zero-pair exclusions hash differs from the declared digest";
    private static final String RECEIPT_DIFFERS = "Zero-pair reserve receipt freeze or case set differs: " + WORKFLOW;
    private static final String ARM_DIFFERS = "Zero-pair reserve receipt arm differs from mapped arms: " + WORKFLOW;
    @TempDir Path temp;

    @Test void k1MatchingDigestWithOneUsablePairIsRefusedBeforeAnyKeyOpening() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, true);
        assertThat(ready.selection().paired()).hasSize(1);
        assertThat(FreezeRecord.sha256(ready.declaration().exclusionsFile()))
                .isEqualTo(ready.declaration().expectedExclusionsSha256());
        assertThatThrownBy(ready::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve has a fixture with a usable output on both arms");
    }

    @Test void k13DrawnZeroPairReserveReSelectsItsOwnReceiptsAndPassesBundleChecks() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        assertThat(ready.selection().paired()).isEmpty();
        assertThat(ready.verifyKeyFree().scopeIds()).containsExactlyInAnyOrder(
                ScopedClassBReserveFixtures.TIP_A, ScopedClassBReserveFixtures.TIP_B,
                ScopedClassBReserveFixtures.TIP_C);
        assertThat(ZeroPairExports.verify(ready.run(), ready.declaration(), ready.bundle(), Set.of()).exportId())
                .isEqualTo(ID);
    }

    @Test void k5UndrawnReserveIsRefusedByTheKeyFreeVerifier() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), ready.declaration(),
                Map.of(WORKFLOW, false), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve workflow is not drawn: " + WORKFLOW);
    }

    @Test void k7ASealedReserveCannotAlsoBeDeclaredZeroPair() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), ready.declaration(),
                Map.of(WORKFLOW, true), Set.of(ID)))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair export id is also a sealed export");
    }

    @Test void k8MalformedReserveIdsAreRefusedSpecifically() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        for (String id : new String[] {"CLASS_B_RESERVE:", "CLASS_B_RESERVE:study_tip",
                "CLASS_B_RESERVE:STUDY_TIPX"}) {
            var declaration = new ZeroPairExports.Declaration(id, ready.declaration().exclusionsFile(),
                    ready.declaration().expectedExclusionsSha256());
            assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), declaration,
                    Map.of(WORKFLOW, true), Set.of()))
                    .as(id).isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                    .hasMessage("Zero-pair reserve id is invalid");
        }
    }

    @Test void k8AValidWorkflowNameAbsentFromFrbParametersIsRefused() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path parameters = temp.resolve("parameters-without-tip.json");
        var root = (com.fasterxml.jackson.databind.node.ObjectNode) IntegritySupport.JSON.readTree(
                Files.readAllBytes(ready.run().parameters()));
        var names = (com.fasterxml.jackson.databind.node.ArrayNode) root.path("frb").path("classBWorkflows");
        for (int index = names.size() - 1; index >= 0; index--)
            if (WORKFLOW.equals(names.get(index).asText())) names.remove(index);
        Files.writeString(parameters, root.toString());
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        ResultsPipeline.FrbRunInput old = ready.run();
        var run = new ResultsPipeline.FrbRunInput(old.repoRoot(), old.freeze(), parameters, old.mapping(),
                old.manifests(), old.baselineMini(), old.baseline41(), old.candidate(), old.reserves(),
                old.compatibilityReports(), old.headCommitTime(), old.ownerDispositions(), old.report(),
                old.synthetic());
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(run, ready.declaration(),
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve workflow is absent from FRB parameters");
    }

    @Test void k9RehashedFileWithSwappedArmIdentityStillFailsAgainstReselection() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path exclusions = ready.declaration().exclusionsFile();
        Files.writeString(exclusions, Files.readString(exclusions).replace(
                ScopedClassBReserveFixtures.LUNA, ScopedClassBReserveFixtures.MINI));
        var declaration = new ZeroPairExports.Declaration(ID, exclusions, FreezeRecord.sha256(exclusions));
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), declaration,
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve exclusions differ from the re-selected scope and arms");
    }

    @Test void committedFreezeAndDigestAreRequired() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var uncommitted = new ZeroPairExports.Declaration("CLASS_B_RESERVE:ASK_COMPANION",
                ready.declaration().exclusionsFile(), ready.declaration().expectedExclusionsSha256());
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), uncommitted,
                Map.of("ASK_COMPANION", true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair export id is not committed in the freeze");
        var malformed = new ZeroPairExports.Declaration(ID, ready.declaration().exclusionsFile(), "not-a-digest");
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), malformed,
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(DIGEST_DIFFERS);
        var mismatch = new ZeroPairExports.Declaration(ID, ready.declaration().exclusionsFile(), "0".repeat(64));
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(ready.run(), mismatch,
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(DIGEST_DIFFERS);
    }

    @Test void sealedSiblingArtifactAndMissingReserveReceiptsAreRefused() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path armFile = ready.declaration().exclusionsFile().resolveSibling("reserve-key.jsonl");
        Files.writeString(armFile, "sealed");
        assertThatThrownBy(ready::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("A sealed-export artifact exists beside the zero-pair exclusions file");
        Files.delete(armFile);
        ResultsPipeline.FrbRunInput original = ready.run();
        var withoutReserve = new ResultsPipeline.FrbRunInput(original.repoRoot(), original.freeze(),
                original.parameters(), original.mapping(), original.manifests(), original.baselineMini(),
                original.baseline41(), original.candidate(), Map.of(), original.compatibilityReports(),
                original.headCommitTime(), original.ownerDispositions(), original.report(), original.synthetic());
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(withoutReserve, ready.declaration(),
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve receipt inputs are missing: " + WORKFLOW);
    }

    @Test void reserveReceiptFreezeAndPrimaryCaseSetMustMatch() throws Exception {
        var wrongFreeze = ZeroPairReserveFixtures.ready(temp.resolve("freeze-case"), false);
        Path baselineFile = wrongFreeze.run().reserves().get(WORKFLOW).baseline().receipt();
        Stage1Receipt baseline = Stage1Receipt.read(baselineFile);
        restamp(baselineFile, baseline, "f".repeat(64), baseline.arm(), baseline.caseSetSha256());
        assertThatThrownBy(wrongFreeze::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(RECEIPT_DIFFERS);
        var wrongCandidateFreeze = ZeroPairReserveFixtures.ready(temp.resolve("candidate-freeze"), false);
        Path wrongCandidateFile = wrongCandidateFreeze.run().reserves().get(WORKFLOW).candidate().receipt();
        Stage1Receipt reserveCandidate = Stage1Receipt.read(wrongCandidateFile);
        restamp(wrongCandidateFile, reserveCandidate, "c".repeat(64), reserveCandidate.arm(),
                reserveCandidate.caseSetSha256());
        assertThatThrownBy(wrongCandidateFreeze::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(RECEIPT_DIFFERS);
        var wrongCase = ZeroPairReserveFixtures.ready(temp.resolve("case-set"), false);
        Path candidateFile = wrongCase.run().reserves().get(WORKFLOW).candidate().receipt();
        Stage1Receipt candidate = Stage1Receipt.read(candidateFile);
        restamp(candidateFile, candidate, candidate.freezeSha256(), candidate.arm(), "e".repeat(64));
        assertThatThrownBy(wrongCase::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(RECEIPT_DIFFERS);
        var wrongBaselineCase = ZeroPairReserveFixtures.ready(temp.resolve("baseline-case-set"), false);
        Path wrongBaselineFile = wrongBaselineCase.run().reserves().get(WORKFLOW).baseline().receipt();
        Stage1Receipt reserveBaseline = Stage1Receipt.read(wrongBaselineFile);
        restamp(wrongBaselineFile, reserveBaseline, reserveBaseline.freezeSha256(),
                reserveBaseline.arm(), "d".repeat(64));
        assertThatThrownBy(wrongBaselineCase::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(RECEIPT_DIFFERS);
    }

    @Test void frozenReserveScopeIncludesEveryPinnedCaseAcrossBothReserveManifests() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp.resolve("extra-scope"), false, true);
        assertThatThrownBy(ready::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve scope differs from frozen reserve cases");
    }

    @Test void reserveBaselineAndCandidateReceiptArmsMustBeTheMappedArms() throws Exception {
        var wrongBaseline = ZeroPairReserveFixtures.ready(temp.resolve("baseline-arm"), false);
        Path baselineFile = wrongBaseline.run().reserves().get(WORKFLOW).baseline().receipt();
        Stage1Receipt baseline = Stage1Receipt.read(baselineFile);
        restamp(baselineFile, baseline, baseline.freezeSha256(), ScopedClassBReserveFixtures.PAID,
                baseline.caseSetSha256());
        assertThatThrownBy(wrongBaseline::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(ARM_DIFFERS);
        var wrongCandidate = ZeroPairReserveFixtures.ready(temp.resolve("candidate-arm"), false);
        Path candidateFile = wrongCandidate.run().reserves().get(WORKFLOW).candidate().receipt();
        Stage1Receipt candidate = Stage1Receipt.read(candidateFile);
        restamp(candidateFile, candidate, candidate.freezeSha256(), ScopedClassBReserveFixtures.PAID,
                candidate.caseSetSha256());
        assertThatThrownBy(wrongCandidate::verifyKeyFree)
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage(ARM_DIFFERS);
    }

    @Test void unpinnedReserveManifestMapsTheSelectionFailureToItsNamedClass() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        ResultsPipeline.FrbRunInput original = ready.run();
        Path wrongManifest = Files.writeString(temp.resolve("wrong-reserve.jsonl"),
                Files.readString(ready.fixture().reserveManifest()));
        var manifests = new LinkedHashMap<>(original.manifests());
        manifests.put("classB.reserve", wrongManifest);
        var unpinned = new ResultsPipeline.FrbRunInput(original.repoRoot(), original.freeze(),
                original.parameters(), original.mapping(), manifests, original.baselineMini(),
                original.baseline41(), original.candidate(), original.reserves(), original.compatibilityReports(),
                original.headCommitTime(), original.ownerDispositions(), original.report(), original.synthetic());
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(unpinned, ready.declaration(),
                Map.of(WORKFLOW, true), Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve re-selection refused: InvalidScopedExport");
    }

    private static void restamp(Path file, Stage1Receipt old, String freezeSha, String arm, String caseSetSha)
            throws Exception {
        new Stage1Receipt(old.head(), freezeSha, arm, old.model(), old.stage(), old.startedAt(), old.endedAt(),
                old.ledgerRecordCount(), old.unreconciled(), caseSetSha, old.cases(), old.triggers(),
                old.deliveredOutputsFileSha256()).write(file);
    }

    @Test void k10BundleFactExclusionReasonAndWidthMustMatchTheZeroPairScope() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var original = ready.bundle().evidence();
        String first = ScopedClassBReserveFixtures.TIP_A;
        Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>();
        facts.put(first + "\u0000" + ScopedClassBReserveFixtures.LUNA,
                new AdjudicatedFacts(1, 0, 0, 0, 0, 0, 0, 0, null));
        refusedBundle(ready, new AdjudicatedLoaded(facts, original.excludedCaseIds(),
                original.requestedQuestionsByCaseId(), original.excludedReasons()),
                "Zero-pair scope case has a scored fact");
        Set<String> omitted = new LinkedHashSet<>(original.excludedCaseIds());
        omitted.remove(first);
        Map<String, String> omittedReasons = new LinkedHashMap<>(original.excludedReasons());
        omittedReasons.remove(first);
        refusedBundle(ready, new AdjudicatedLoaded(Map.of(), omitted,
                original.requestedQuestionsByCaseId(), omittedReasons),
                "Zero-pair scope case is omitted from the bundle's excluded cases");
        Map<String, String> reasons = new LinkedHashMap<>(original.excludedReasons());
        reasons.put(first, "SHORT_DELIVERY");
        refusedBundle(ready, new AdjudicatedLoaded(Map.of(), original.excludedCaseIds(),
                original.requestedQuestionsByCaseId(), reasons),
                "Zero-pair scope case reason differs in the bundle");
        Map<String, Integer> widths = new LinkedHashMap<>(original.requestedQuestionsByCaseId());
        widths.put(first, 2);
        refusedBundle(ready, new AdjudicatedLoaded(Map.of(), original.excludedCaseIds(), widths,
                original.excludedReasons()), "Zero-pair scope case width differs in the bundle");
    }

    private static void refusedBundle(ZeroPairReserveFixtures.Ready ready, AdjudicatedLoaded evidence,
            String message) {
        var bundle = new FrbEvidenceBundle(evidence, evidence.requestedQuestionsByCaseId(),
                Map.of(WORKFLOW, true), Set.of());
        assertThatThrownBy(() -> ZeroPairExports.verify(ready.run(), ready.declaration(), bundle, Set.of()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessage(message);
    }
}
