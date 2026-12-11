package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks,
 * anchors, ledgers, opens, R28 and audits use S_r. Z_r requires sealed CLASS_B_PRIMARY; a zero-pair
 * primary refuses every reserve declaration.
 */
class ZeroPairReserveAssemblyTest {
    @TempDir Path temp;

    private static ZeroPairSources source(ZeroPairReserveFixtures.Ready ready) {
        return new ZeroPairSources(ready.run().freeze(), ready.run().parameters(), ready.run().mapping(),
                ready.run().manifests(), ready.declaration());
    }

    private static FrbBundleAssembler.Assembled binding(ZeroPairReserveFixtures.Ready ready) {
        String role = ClassAEvidenceAssembler.zeroPairExclusionsRole(ZeroPairReserveFixtures.ID);
        var part = ClassBEvidenceAssembler.zeroPairReservePart(source(ready));
        var decision = new ReserveDecisionRecord.WorkflowDecision(ZeroPairReserveFixtures.WORKFLOW,
                1, true, false, "0".repeat(64));
        var record = new ReserveDecisionRecord(1, List.of(decision), "0".repeat(64),
                "0".repeat(64), "2026-11-16T00:00:00Z");
        var classB = new ClassBAssembly(ready.bundle().evidence(), List.of(part), record,
                java.util.Set.of(ZeroPairReserveFixtures.WORKFLOW), new SourceDigests(new TreeMap<>()),
                List.of(decision));
        return new FrbBundleAssembler.Assembled(ready.bundle(), Map.of(), Map.of(),
                new ArrayList<>(), classB,
                new TreeMap<>(Map.of(role, ready.declaration().expectedExclusionsSha256())), List.of());
    }

    private static void invokeBinding(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = FrbBundleAssembler.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(null, args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T accessor(Object value, String name) throws Exception {
        Method method = value.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return (T) method.invoke(value);
    }

    private Object existingAssembly(boolean drawn) throws Exception {
        FrbBundleAssemblerTest owner = new FrbBundleAssemblerTest();
        owner.temp = temp.resolve(drawn ? "drawn" : "undrawn");
        Files.createDirectories(owner.temp);
        Method setup = FrbBundleAssemblerTest.class.getDeclaredMethod("setup", boolean.class);
        setup.setAccessible(true);
        return setup.invoke(owner, drawn);
    }

    private void assembleWithZeroReserve(Object existing, ClassBAssembly classB,
            ZeroPairSources reserveZero) throws Exception {
        FrbBundleAssembler.Assembled assembled = accessor(existing, "assembled");
        Object classA = accessor(existing, "a");
        ClassASources classASources = accessor(classA, "sources");
        ClassBSources classBSources = accessor(existing, "b");
        Method method = FrbBundleAssembler.class.getDeclaredMethod("assembleParts", List.class,
                List.class, List.class, List.class, ClassBAssembly.class, ClassBSources.class, List.class);
        method.setAccessible(true);
        try {
            method.invoke(null, assembled.classAAssemblies(), List.of(classASources), List.of(),
                    List.of(), classB, classBSources, List.of(reserveZero));
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) throw runtime;
            throw exception;
        }
    }

    private ZeroPairSources reserveSource(Object existing) throws Exception {
        ResultsPipeline.FrbRunInput run = accessor(existing, "run");
        Path file = temp.resolve("probe-zero-reserve.jsonl");
        Files.writeString(file, "{}\n");
        var declaration = new ZeroPairExports.Declaration(ZeroPairReserveFixtures.ID,
                file, FreezeRecord.sha256(file));
        return new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(), run.manifests(), declaration);
    }

    @Test void k5BundleAssemblerRefusesUndrawnZeroPairReserve() throws Exception {
        Object existing = existingAssembly(false);
        FrbBundleAssembler.Assembled assembled = accessor(existing, "assembled");
        ResultsPipeline.FrbRunInput run = accessor(existing, "run");
        java.util.Set<String> ids = new java.util.TreeSet<>();
        ResultsPipeline.loadReserveCases(run.manifests(), FreezeRecord.load(run.freeze()))
                .forEach((id, row) -> { if (ZeroPairReserveFixtures.WORKFLOW.equals(row.workflow())) ids.add(id); });
        ClassBAssembly old = assembled.classB();
        var part = new FrbEvidenceBundle.ReservePart(ZeroPairReserveFixtures.WORKFLOW,
                old.primary(), ids);
        var classB = new ClassBAssembly(old.primary(), List.of(part), old.decision(),
                old.classBWorkflowNames(), old.digests(), old.decisions());
        ZeroPairSources reserveZero = reserveSource(existing);
        assertThatThrownBy(() -> assembleWithZeroReserve(existing, classB, reserveZero))
                .isInstanceOf(InvalidFrbBundle.class)
                .hasMessage("Zero-pair reserve is undrawn, duplicated or sealed: " + ZeroPairReserveFixtures.WORKFLOW);
    }

    @Test void k7BundleAssemblerRefusesSealedAndDeclaredReserve() throws Exception {
        Object existing = existingAssembly(true);
        FrbBundleAssembler.Assembled assembled = accessor(existing, "assembled");
        ZeroPairSources reserveZero = reserveSource(existing);
        assertThatThrownBy(() -> assembleWithZeroReserve(existing, assembled.classB(), reserveZero))
                .isInstanceOf(InvalidFrbBundle.class)
                .hasMessage("Zero-pair reserve is undrawn, duplicated or sealed: " + ZeroPairReserveFixtures.WORKFLOW);
    }

    @Test void k13BindingRequiresNoReserveProvenanceForADrawnZeroPairPart() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        invokeBinding("bindReserves", new Class<?>[] {FrbBundleAssembler.Assembled.class,
                ResultsPipeline.ProvenanceLogs.class}, binding(ready),
                new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), List.of(ready.declaration())));
    }

    @Test void k13BindingIncludesTheReserveDeclarationAndItsDigest() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        invokeBinding("bindZeroPairs", new Class<?>[] {FrbBundleAssembler.Assembled.class,
                ResultsPipeline.FrbRunInput.class, ResultsPipeline.ProvenanceLogs.class}, binding(ready),
                ready.run(), new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), List.of(ready.declaration())));
    }

    @Test void k13KeyFreeReservePartHasOnlyPinnedWidthOneMissingArmExclusions() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var part = ClassBEvidenceAssembler.zeroPairReservePart(source(ready));
        assertThat(part.workflow()).isEqualTo(ZeroPairReserveFixtures.WORKFLOW);
        assertThat(part.frozenReserveCaseIds()).containsExactlyInAnyOrder(
                ScopedClassBReserveFixtures.TIP_A, ScopedClassBReserveFixtures.TIP_B,
                ScopedClassBReserveFixtures.TIP_C);
        assertThat(part.facts().byCaseArm()).isEmpty();
        assertThat(part.facts().excludedCaseIds()).isEqualTo(part.frozenReserveCaseIds());
        assertThat(part.facts().requestedQuestionsByCaseId().values()).containsOnly(1);
        assertThat(part.facts().excludedReasons().values()).containsOnly(PlacementSidecar.MISSING_ARM_OUTPUT);
    }

    @Test void assemblyRefusesAnUncommittedReserveIdAndMismatchedDeclaredDigest() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var uncommitted = new ZeroPairExports.Declaration("CLASS_B_RESERVE:ASK_COMPANION",
                ready.declaration().exclusionsFile(), ready.declaration().expectedExclusionsSha256());
        var uncommittedSource = new ZeroPairSources(ready.run().freeze(), ready.run().parameters(),
                ready.run().mapping(), ready.run().manifests(), uncommitted);
        assertThatThrownBy(() -> ClassBEvidenceAssembler.zeroPairReservePart(uncommittedSource))
                .isInstanceOf(InvalidClassBAssembly.class)
                .hasMessage("Zero-pair reserve export id is not committed in the freeze");
        var mismatch = new ZeroPairExports.Declaration(ZeroPairReserveFixtures.ID,
                ready.declaration().exclusionsFile(), "0".repeat(64));
        var mismatchSource = new ZeroPairSources(ready.run().freeze(), ready.run().parameters(),
                ready.run().mapping(), ready.run().manifests(), mismatch);
        assertThatThrownBy(() -> ClassBEvidenceAssembler.zeroPairReservePart(mismatchSource))
                .isInstanceOf(InvalidClassBAssembly.class)
                .hasMessage("Zero-pair exclusions hash differs from the declared digest");
    }

    @Test void k6BundleAssemblerRefusesReserveDeclarationBesideZeroPairPrimary() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var primary = new ZeroPairExports.Declaration("CLASS_B_PRIMARY",
                ready.declaration().exclusionsFile(), ready.declaration().expectedExclusionsSha256());
        var classB = new ClassBSources(null, null, null, null, Map.of(), null, Map.of(),
                null, null, null, primary);
        var sources = new FrbBundleAssembler.Sources(List.of(), classB, List.of(source(ready)));
        assertThatThrownBy(() -> FrbBundleAssembler.assemble(sources))
                .isInstanceOf(InvalidFrbBundle.class)
                .hasMessage("A reserve zero-pair declaration cannot exist beside a zero-pair class-B primary");
    }
}
