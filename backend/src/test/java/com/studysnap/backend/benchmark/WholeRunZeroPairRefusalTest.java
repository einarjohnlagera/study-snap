package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ENG-25c-2b (B8, whole-run half): the relaxations cannot be reached by a partial run or by a declaration beside
 * real custody. Each refusal asserts the exact exception and message (or the failed step and message).
 */
class WholeRunZeroPairRefusalTest {
    private static final String TIP = WholeRunZeroPairFixtures.TIP;
    private static final String NO_NOTES = "At least one noted anchor text is required";
    private static final String NO_CLASS_A = "Complete class-A exports and class-B sources required";
    private static final String LACK_FINDINGS = "Class-A workflows lack complete findings";
    private static final String SOURCES_DIFFER = "Zero-pair sources differ from assembled parts";
    private static final String FROZEN_DIFFERS = "Frozen source differs from the assembled digest";
    private static final String COVERAGE = "Empty primary exports require zero-pair declarations covering every "
            + "frozen primary case";
    private static final String UNLISTED_LOG = "A note names an access log that the provenance does not list";
    private static final String HASH = "a".repeat(64);
    private static final String EXPORTS_DIRECTORY = "exports";
    private static final String NOTE_FILE = "access.jsonl";
    private static final String NOTE_TEXT = "noted";
    @TempDir Path temp;

    private record Whole(WholeRunZeroPairFixtures.Built built, WholeRunZeroPairFixtures.Exports exports) {
        FrbBundleAssembler.Sources sources() { return built.bundleSources(exports); }
        FrbOperator.Sources operator() { return built.operatorSources(exports); }
    }

    private Whole whole() throws Exception {
        var built = WholeRunZeroPairFixtures.build(temp, new WholeRunZeroPairFixtures.Sizes(2, 2, 2), true, true,
                WholeRunZeroPairFixtures.FRESH_FAILS);
        return new Whole(built, built.export(Files.createDirectories(built.root.resolve(EXPORTS_DIRECTORY))));
    }

    private static FrbOperator.Sources withNotes(FrbOperator.Sources base, Map<Path, String> notes) {
        return new FrbOperator.Sources(base.bundleSources(), base.run(), base.frb(), notes, base.ledgers(),
                base.freshNotedHeadsByLockSha256(), base.owner(), null);
    }

    private static FrbOperator.Sources withFrb(FrbOperator.Sources base, ResultsPipeline.FrbInput frb) {
        return new FrbOperator.Sources(base.bundleSources(), base.run(), frb, base.notedAnchorTextByAccessLog(),
                base.ledgers(), base.freshNotedHeadsByLockSha256(), base.owner(), null);
    }

    private static FindingsLedger.ExternalHeads heads() {
        FindingsLedger.ExternalHead head = new FindingsLedger.ExternalHead(1, HASH);
        return new FindingsLedger.ExternalHeads(head, head, head);
    }

    // ---- the keyless shape ----

    @Test void onlyAClassBPrimaryDeclarationBesideNoPrimaryAndNoReserveIsKeyless() throws Exception {
        Whole whole = whole();
        var all = whole.exports().all();
        assertThat(FrbProvenance.keyless(new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), all))).isTrue();
        assertThat(FrbProvenance.keyless(null)).isFalse();
        assertThat(FrbProvenance.keyless(new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(),
                whole.exports().classADeclarations()))).isFalse();
        assertThat(FrbProvenance.keyless(new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), List.of()))).isFalse();
        assertThat(FrbProvenance.keyless(new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(TIP, reserveExport()),
                all))).isFalse();
        var primary = new ResultsPipeline.PrimaryExport(whole.built().root.resolve("x"), whole.built().root.resolve("x"),
                whole.built().root.resolve("x"), whole.built().root, null, null);
        assertThat(FrbProvenance.keyless(new ResultsPipeline.ProvenanceLogs(List.of(primary), Map.of(), all))).isFalse();
    }

    private ResultsPipeline.ReserveExport reserveExport() {
        Path any = temp.resolve("any");
        return new ResultsPipeline.ReserveExport(TIP, any, any, any, any, any, any, any, Map.of());
    }

    @Test void routeLedgersPermitTwoEqualEmptyMapsOnly() {
        var none = new RouteClassificationInputs.RouteLedgers(Map.of(), Map.of());
        assertThat(none.ledgersByLockSha256()).isEmpty();
        assertThat(none.notedHeadsByLockSha256()).isEmpty();
        Map<String, FindingsLedger.ExternalHeads> one = Map.of(HASH, heads());
        Map<String, FindingsLedger.ExternalHeads> noHeads = Map.of();
        Map<String, FindingsLedger> noLedgers = Map.of();
        assertThatThrownBy(() -> new RouteClassificationInputs.RouteLedgers(noLedgers, one))
                .isInstanceOf(RouteClassificationInputs.InvalidRouteInputs.class);
        assertThatThrownBy(() -> new RouteClassificationInputs.RouteLedgers(null, noHeads))
                .isInstanceOf(RouteClassificationInputs.InvalidRouteInputs.class);
        assertThatThrownBy(() -> new RouteClassificationInputs.RouteLedgers(noLedgers, null))
                .isInstanceOf(RouteClassificationInputs.InvalidRouteInputs.class);
    }

    // ---- B8 (iv), (v): a keyless run with a note or a ledger ----

    @Test void aKeylessRunWithANoteNamesNoListedAccessLogAndFailsAtAnchors() throws Exception {
        Whole whole = whole();
        FrbOperator.Sources withNote = withNotes(whole.operator(),
                Map.of(whole.built().root.resolve(NOTE_FILE), NOTE_TEXT));
        FrbOperator.Outcome outcome = FrbOperator.run(withNote);
        assertThat(outcome.failedStep()).isEqualTo(FrbOperator.Step.ANCHORS);
        assertThat(outcome.failure()).contains(UNLISTED_LOG);
        assertThat(outcome.completedSteps()).isEmpty();
        assertThat(outcome.report()).isNull();
        assertThat(Files.exists(whole.built().run.report())).isFalse();
    }

    // ---- B8 (vi): coverage of every frozen primary case ----

    @Test void aWholeRunMissingOneClassADeclarationIsRefusedForCoverage() throws Exception {
        Whole whole = whole();
        var bundle = FrbBundleAssembler.assemble(whole.sources()).bundle();
        for (var removed : whole.exports().classADeclarations()) {
            List<ZeroPairExports.Declaration> remaining = new ArrayList<>(whole.exports().all());
            remaining.remove(removed);
            var logs = new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), remaining);
            var partial = new ResultsPipeline.FrbInput(bundle, null, null, logs);
            ResultsPipeline.FrbRunInput run = whole.built().run;
            assertThatThrownBy(() -> FrbProvenance.verify(run, partial))
                    .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessage(COVERAGE);
        }
    }

    @Test void theCompleteWholeRunIsVerifiedWithNoOpeningToOrder() throws Exception {
        Whole whole = whole();
        var bundle = FrbBundleAssembler.assemble(whole.sources()).bundle();
        FrbProvenance.Verified verified = FrbProvenance.verify(whole.built().run,
                whole.built().frb(whole.exports(), bundle));
        assertThat(verified.minimumPrimaryOpen()).isNull();
        assertThat(verified.record()).isNull();
        assertThat(verified.zeroPairs()).hasSize(3);
        assertThat(verified.decisions()).isNotEmpty().allSatisfy(decision -> {
            assertThat(decision.reserveDrawn()).isFalse();
            assertThat(decision.primaryPairs()).isZero();
        });
    }

    // ---- B8 (x), (xi), (xii), (xiii): the assembler ----

    @Test void sourcesWithNoClassAExportAndNoZeroPairAreRefused() throws Exception {
        Whole whole = whole();
        ClassBSources classB = whole.sources().classB();
        List<ClassASources> noSealed = List.of();
        List<ZeroPairSources> noZero = List.of();
        List<ZeroPairSources> nullZero = null;
        assertThatThrownBy(() -> new FrbBundleAssembler.Sources(noSealed, classB, noZero))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(NO_CLASS_A);
        assertThatThrownBy(() -> new FrbBundleAssembler.Sources(noSealed, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(NO_CLASS_A);
        assertThatThrownBy(() -> new FrbBundleAssembler.Sources(noSealed, classB, nullZero))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(NO_CLASS_A);
        assertThat(new FrbBundleAssembler.Sources(noSealed, classB, whole.sources().zeroPairs()).classAExports())
                .isEmpty();
    }

    @Test void zeroPairPartsCoveringOnlyPartOfTheClassAWorkflowsAreRefusedByTheAssembler() throws Exception {
        Whole whole = whole();
        var one = new FrbBundleAssembler.Sources(List.of(), whole.sources().classB(),
                List.of(whole.sources().zeroPairs().getFirst()));
        assertThatThrownBy(() -> FrbBundleAssembler.assemble(one))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(LACK_FINDINGS);
    }

    private static FrbBundleAssembler.Assembled seam(FrbBundleAssembler.Assembled assembled,
            List<ZeroPairSources> sources, ClassBSources classB) {
        return FrbBundleAssembler.assembleParts(List.of(), List.of(), assembled.zeroPairs(), sources,
                assembled.classB(), classB);
    }

    @Test void theAssemblerSeamRefusesZeroPairSourcesThatDoNotMatchTheAssembledParts() throws Exception {
        Whole whole = whole();
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(whole.sources());
        ClassBSources classB = whole.sources().classB();
        List<ZeroPairSources> sources = whole.sources().zeroPairs();
        List<ZeroPairSources> fewer = List.of(sources.getFirst());
        List<ZeroPairSources> none = List.of();
        var other = new ZeroPairSources(sources.getFirst().freezeFile(), sources.getFirst().parametersFile(),
                sources.getFirst().mappingFile(), sources.getFirst().manifests(), whole.exports().classB());
        List<ZeroPairSources> swapped = List.of(sources.getFirst(), other);
        assertThatThrownBy(() -> seam(assembled, fewer, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(SOURCES_DIFFER);
        assertThatThrownBy(() -> seam(assembled, none, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(SOURCES_DIFFER);
        assertThatThrownBy(() -> seam(assembled, swapped, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(SOURCES_DIFFER);
        var again = seam(assembled, sources, classB);
        assertThat(again.bundle()).isEqualTo(assembled.bundle());
        assertThat(again.digests()).isEqualTo(assembled.digests());
    }

    @Test void aDuplicatedAssembledPartWithASingleSourceIsRefusedAsDifferingSources() throws Exception {
        Whole whole = whole();
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(whole.sources());
        ClassBSources classB = whole.sources().classB();
        List<ZeroPairSources> sources = whole.sources().zeroPairs();
        List<ZeroPairSources> one = List.of(sources.getFirst());
        var first = assembled.zeroPairs().stream()
                .filter(part -> part.declaration().equals(one.getFirst().declaration())).findFirst().orElseThrow();
        List<ZeroPairAssembly> doubled = List.of(first, first);
        var classBPart = assembled.classB();
        assertThatThrownBy(() -> FrbBundleAssembler.assembleParts(List.of(), List.of(), doubled, one, classBPart, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(SOURCES_DIFFER);
    }

    /** A byte-different, semantically identical copy (pretty-printed JSON) at another path, with its sidecar. */
    private static Path pretty(Path original, Path directory) throws Exception {
        Path other = Files.createDirectories(directory).resolve(original.getFileName());
        JsonNode tree = IntegritySupport.JSON.readTree(original.toFile());
        Files.writeString(other, IntegritySupport.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(tree));
        Files.writeString(IntegritySupport.detached(other), FreezeRecord.sha256(other));
        assertThat(FreezeRecord.sha256(other)).isNotEqualTo(FreezeRecord.sha256(original));
        return other;
    }

    /** The index of the source the assembler does NOT read its frozen files from (the larger export id). */
    private static int unreadIndex(List<ZeroPairSources> sources) {
        return sources.get(0).declaration().exportId().compareTo(sources.get(1).declaration().exportId()) > 0 ? 0 : 1;
    }

    @Test void aFrozenFreezeFileThatIsSemanticallyIdenticalButByteDifferentIsRefusedByTheDigestCheck() throws Exception {
        Whole whole = whole();
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(whole.sources());
        ClassBSources classB = whole.sources().classB();
        Path other = pretty(whole.built().run.freeze(), whole.built().root.resolve("pretty-freeze"));
        assertThat(FreezeRecord.load(other).placementCommitments())
                .isEqualTo(FreezeRecord.load(whole.built().run.freeze()).placementCommitments());
        List<ZeroPairSources> original = whole.sources().zeroPairs();
        List<ZeroPairSources> shifted = new ArrayList<>();
        for (ZeroPairSources source : original)
            shifted.add(new ZeroPairSources(other, source.parametersFile(), source.mappingFile(), source.manifests(),
                    source.declaration()));
        // Only the source that is NOT read is shifted: every source must be checked, not just the one read.
        List<ZeroPairSources> mixed = new ArrayList<>(original);
        mixed.set(unreadIndex(original), shifted.get(unreadIndex(original)));
        assertThatThrownBy(() -> seam(assembled, shifted, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(FROZEN_DIFFERS);
        assertThatThrownBy(() -> seam(assembled, mixed, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(FROZEN_DIFFERS);
    }

    @Test void aFrozenParametersFileThatIsSemanticallyIdenticalButByteDifferentIsRefusedByTheDigestCheck()
            throws Exception {
        Whole whole = whole();
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(whole.sources());
        ClassBSources classB = whole.sources().classB();
        Path other = pretty(whole.built().run.parameters(), whole.built().root.resolve("pretty-parameters"));
        List<ZeroPairSources> original = whole.sources().zeroPairs();
        List<ZeroPairSources> shifted = new ArrayList<>();
        for (ZeroPairSources source : original)
            shifted.add(new ZeroPairSources(source.freezeFile(), other, source.mappingFile(), source.manifests(),
                    source.declaration()));
        List<ZeroPairSources> mixed = new ArrayList<>(original);
        mixed.set(unreadIndex(original), shifted.get(unreadIndex(original)));
        assertThatThrownBy(() -> seam(assembled, shifted, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(FROZEN_DIFFERS);
        assertThatThrownBy(() -> seam(assembled, mixed, classB))
                .isInstanceOf(InvalidFrbBundle.class).hasMessage(FROZEN_DIFFERS);
    }

    // ---- B8 (xiv), (xv): the keyless predicate needs all three conditions ----

    @Test void emptyPrimariesWithoutAClassBDeclarationAndNoNotesAreRefusedAtConstruction() throws Exception {
        Whole whole = whole();
        FrbOperator.Sources base = whole.operator();
        var frb = new ResultsPipeline.FrbInput(base.frb().bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), whole.exports().classADeclarations()));
        assertThatThrownBy(() -> withFrb(base, frb))
                .isInstanceOf(FrbOperator.InvalidOperatorInputs.class).hasMessage(NO_NOTES);
    }

    @Test void emptyPrimariesWithAReserveExportAndNoNotesAreRefusedAtConstruction() throws Exception {
        Whole whole = whole();
        FrbOperator.Sources base = whole.operator();
        var frb = new ResultsPipeline.FrbInput(base.frb().bundle(), null, null,
                new ResultsPipeline.ProvenanceLogs(List.of(), new HashMap<>(Map.of(TIP, reserveExport())),
                        whole.exports().all()));
        assertThatThrownBy(() -> withFrb(base, frb))
                .isInstanceOf(FrbOperator.InvalidOperatorInputs.class).hasMessage(NO_NOTES);
    }

    @Test void theKeylessWholeRunConstructsWithEmptyNotesLedgersAndHeads() throws Exception {
        Whole whole = whole();
        FrbOperator.Sources sources = whole.operator();
        assertThat(sources.notedAnchorTextByAccessLog()).isEmpty();
        assertThat(sources.ledgers().ledgersByLockSha256()).isEmpty();
        assertThat(sources.freshNotedHeadsByLockSha256()).isEmpty();
    }
}
