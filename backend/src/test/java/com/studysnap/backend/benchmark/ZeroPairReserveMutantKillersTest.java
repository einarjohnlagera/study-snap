package com.studysnap.backend.benchmark;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * Exact-refusal killers for the 5h-3b-1c-1 survivors (R3, R4, P1, P2, B2, B6, B7, C1, C3; B5 and B8 are killed by
 * ZeroPairReserveEndToEndTest). D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance
 * reserves, locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed CLASS_B_PRIMARY; a
 * zero-pair primary refuses every reserve declaration.
 */
class ZeroPairReserveMutantKillersTest {
    private static final String WORKFLOW = ZeroPairReserveFixtures.WORKFLOW;
    private static final String ID = ZeroPairReserveFixtures.ID;
    private static final String RESERVE_MANIFEST = "classB.reserve";
    private static final String MISSING_RECEIPTS = "Zero-pair reserve receipt inputs are missing: " + WORKFLOW;
    private static final String MISSING_MANIFEST = "Zero-pair reserve lacks the class-B reserve manifest";
    private static final String DUPLICATED_OR_UNDRAWN =
            "Zero-pair reserve declaration is duplicated or undrawn: " + WORKFLOW;
    private static final String ASSEMBLY_DUPLICATED = "Zero-pair reserve is undrawn, duplicated or sealed: " + WORKFLOW;
    private static final String DECLARATIONS_DIFFER = "Zero-pair declarations differ from assembled parts";
    private static final String REHASH_DIFFERS = "Binding differs: zeroPair[" + ID + "].exclusions";
    private static final String FREEZE_SHA_DIFFERS = "Class-B freeze parameter or mapping SHA-256 differs";
    private static final String NO_FROZEN_CASES = "Zero-pair reserve has no frozen cases";
    private static final String NEWLINE = "\n";
    @TempDir Path temp;

    // ---- ZeroPairExports.verifyReserveKeyFree (R3, R4) ----

    private static ResultsPipeline.FrbRunInput withReserves(ResultsPipeline.FrbRunInput run,
            Map<String, Path> manifests, Map<String, ResultsPipeline.ReserveArms> reserves) {
        return new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                manifests, run.baselineMini(), run.baseline41(), run.candidate(), reserves,
                run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                run.synthetic());
    }

    @Test void r3ANullBaselineReserveArmIsRefusedAsMissingReceiptInputs() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var arms = ready.run().reserves().get(WORKFLOW);
        var run = withReserves(ready.run(), ready.run().manifests(),
                Map.of(WORKFLOW, new ResultsPipeline.ReserveArms(null, arms.candidate())));
        var declaration = ready.declaration();
        Map<String, Boolean> drawn = Map.of(WORKFLOW, true);
        Set<String> sealed = Set.of();
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(run, declaration, drawn, sealed))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessage(MISSING_RECEIPTS);
    }

    @Test void r3ANullCandidateReserveArmIsRefusedAsMissingReceiptInputs() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var arms = ready.run().reserves().get(WORKFLOW);
        var run = withReserves(ready.run(), ready.run().manifests(),
                Map.of(WORKFLOW, new ResultsPipeline.ReserveArms(arms.baseline(), null)));
        var declaration = ready.declaration();
        Map<String, Boolean> drawn = Map.of(WORKFLOW, true);
        Set<String> sealed = Set.of();
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(run, declaration, drawn, sealed))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessage(MISSING_RECEIPTS);
    }

    @Test void r4ARunWithoutTheClassBReserveManifestIsRefusedByName() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Map<String, Path> manifests = new HashMap<>(ready.run().manifests());
        manifests.remove(RESERVE_MANIFEST);
        var run = withReserves(ready.run(), Map.copyOf(manifests), ready.run().reserves());
        var declaration = ready.declaration();
        Map<String, Boolean> drawn = Map.of(WORKFLOW, true);
        Set<String> sealed = Set.of();
        assertThatThrownBy(() -> ZeroPairExports.verifyReserveKeyFree(run, declaration, drawn, sealed))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class).hasMessage(MISSING_MANIFEST);
    }

    // ---- FrbProvenance partition (P1, P2) ----

    @Test void p1TheSameZeroPairReserveDeclaredTwiceIsRefusedBeforeAnyOtherCheck() throws Exception {
        var built = ZeroPairReserveSealedRunFixtures.build(temp);
        var assembled = FrbBundleAssembler.assemble(built.sources());
        var frb = built.frb(assembled.bundle(), List.of(built.declaration(), built.declaration()));
        var run = built.run();
        assertThatThrownBy(() -> FrbProvenance.verify(run, frb))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessage(DUPLICATED_OR_UNDRAWN);
    }

    @Test void p2AnUndrawnZeroPairReserveDeclarationBesideASealedPrimaryIsRefused() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp;
        var fixture = builder.fixture(false, 0);
        Path directory = Files.createDirectories(temp.resolve("undrawn-zero-reserve"));
        Path exclusions = Files.writeString(directory.resolve("reserve-arm.jsonl.exclusions.jsonl"), "{}\n");
        var declaration = new ZeroPairExports.Declaration(ID, exclusions, FreezeRecord.sha256(exclusions));
        var original = fixture.frb();
        assertThat(original.provenance().reserves()).isEmpty();
        assertThat(fixture.run().reserves()).isEmpty();
        var input = new ResultsPipeline.FrbInput(original.bundle(), original.reserveRecordFile(),
                original.verification(), new ResultsPipeline.ProvenanceLogs(original.provenance().primaries(),
                        Map.of(), List.of(declaration)));
        var run = fixture.run();
        assertThatThrownBy(() -> FrbProvenance.verify(run, input))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessage(DUPLICATED_OR_UNDRAWN);
    }

    // ---- FrbBundleAssembler (B2, B6, B7) ----

    @Test void b2DuplicatedZeroPairReserveSourcesAreRefusedByThePublicAssembler() throws Exception {
        var built = ZeroPairReserveSealedRunFixtures.build(temp);
        ZeroPairSources zero = built.zeroSource(built.declaration());
        var sources = new FrbBundleAssembler.Sources(built.sources().classAExports(), built.sources().classB(),
                List.of(zero, zero));
        assertThatThrownBy(() -> FrbBundleAssembler.assemble(sources))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(ASSEMBLY_DUPLICATED);
    }

    @Test void b6ADeclaredDigestDifferingFromTheAssembledDigestIsRefusedAtBinding() throws Exception {
        var built = ZeroPairReserveSealedRunFixtures.build(temp);
        var assembled = FrbBundleAssembler.assemble(built.sources());
        String other = "f".repeat(64);
        assertThat(other).isNotEqualTo(built.declaration().expectedExclusionsSha256());
        var wrongDigest = new ZeroPairExports.Declaration(ID, built.declaration().exclusionsFile(), other);
        var frb = built.frb(assembled.bundle(), List.of(wrongDigest));
        var run = built.run();
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(assembled, run, frb))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(DECLARATIONS_DIFFER);
    }

    @Test void b7AnExclusionsFileChangedAfterAssemblyIsRefusedByTheRehash() throws Exception {
        var built = ZeroPairReserveSealedRunFixtures.build(temp);
        var assembled = FrbBundleAssembler.assemble(built.sources());
        var frb = built.frb(assembled.bundle());
        var run = built.run();
        Path file = built.declaration().exclusionsFile();
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8) + NEWLINE);
        assertThat(FreezeRecord.sha256(file)).isNotEqualTo(built.declaration().expectedExclusionsSha256());
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(assembled, run, frb))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(REHASH_DIFFERS);
    }

    // ---- ClassBEvidenceAssembler.zeroPairReservePart (C1, C3) ----

    private static Path changedCopy(Path source, Path directory) throws Exception {
        Files.createDirectories(directory);
        Path copy = directory.resolve(source.getFileName());
        Files.write(copy, (Files.readString(source, StandardCharsets.UTF_8) + NEWLINE).getBytes(StandardCharsets.UTF_8));
        Files.writeString(IntegritySupport.detached(copy), FreezeRecord.sha256(copy));
        return copy;
    }

    @Test void c1AParametersFileWhoseShaDiffersFromTheFreezeIsRefused() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path parameters = changedCopy(ready.run().parameters(), temp.resolve("changed-parameters"));
        assertThat(FreezeRecord.sha256(parameters)).isNotEqualTo(FreezeRecord.load(ready.run().freeze()).parametersSha256());
        var source = new ZeroPairSources(ready.run().freeze(), parameters, ready.run().mapping(),
                ready.run().manifests(), ready.declaration());
        assertThatThrownBy(() -> ClassBEvidenceAssembler.zeroPairReservePart(source))
                .isInstanceOf(InvalidClassBAssembly.class).hasMessage(FREEZE_SHA_DIFFERS);
    }

    @Test void c1AMappingFileWhoseShaDiffersFromTheFreezeIsRefused() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path mapping = changedCopy(ready.run().mapping(), temp.resolve("changed-mapping"));
        assertThat(FreezeRecord.sha256(mapping)).isNotEqualTo(FreezeRecord.load(ready.run().freeze()).evidenceMappingSha256());
        var source = new ZeroPairSources(ready.run().freeze(), ready.run().parameters(), mapping,
                ready.run().manifests(), ready.declaration());
        assertThatThrownBy(() -> ClassBEvidenceAssembler.zeroPairReservePart(source))
                .isInstanceOf(InvalidClassBAssembly.class).hasMessage(FREEZE_SHA_DIFFERS);
    }

    @Test void c3APinnedReserveManifestWithNoRowsForTheWorkflowIsRefused() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Path directory = Files.createDirectories(temp.resolve("no-tip-rows"));
        Path manifest = directory.resolve("classB.reserve.jsonl");
        List<String> others = Files.readAllLines(ready.fixture().reserveManifest()).stream()
                .filter(line -> line.contains(ScopedClassBReserveFixtures.COLLECTION_A)).toList();
        assertThat(others).hasSize(1);
        Files.writeString(manifest, String.join(NEWLINE, others) + NEWLINE);
        FreezeRecord old = FreezeRecord.load(ready.run().freeze());
        Map<String, String> pins = new LinkedHashMap<>(old.manifests());
        pins.put(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest));
        assertThat(old.placementCommitments()).containsKey(ID);
        FreezeRecord changed = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(), old.parametersSha256(),
                pins, old.prompts(), old.arms(), old.baselineModelsByRoute(), old.ownerApprovalDate(),
                old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(), old.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(temp.resolve("no-tip-freeze"), changed);
        FreezeRecord.load(freeze);
        Map<String, Path> manifests = new HashMap<>(ready.run().manifests());
        manifests.put(RESERVE_MANIFEST, manifest);
        var source = new ZeroPairSources(freeze, ready.run().parameters(), ready.run().mapping(),
                Map.copyOf(manifests), ready.declaration());
        assertThatThrownBy(() -> ClassBEvidenceAssembler.zeroPairReservePart(source))
                .isInstanceOf(InvalidClassBAssembly.class).hasMessage(NO_FROZEN_CASES);
    }
}
