package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ENG-25c-2a: key-free assembly of a declared zero-pair class-B primary part, and the decisions carrier. */
class ZeroPairClassBAssemblyTest {
    private static final String WORKFLOW = ZeroPairClassBFixtures.WORKFLOW;
    private static final String PART_REFUSED = "carries no export, record, seal, lock or reserve";
    @TempDir Path temp;

    private ZeroPairClassBFixtures.Built built;
    private ZeroPairExports.Declaration declaration;

    private void ready(int cases) throws Exception {
        built = ZeroPairClassBFixtures.build(temp, cases, ZeroPairClassBFixtures.FRESH_FAILS);
        declaration = built.declare(built.export(built.root.resolve("out")));
    }

    private ClassBSources sources(ZeroPairExports.Declaration zeroPair, Path record, Path seal, Path lock) {
        var run = built.run;
        return new ClassBSources(run.freeze(), run.parameters(), run.mapping(), run.candidate().receipt(),
                run.manifests(), null, Map.of(), record, seal, lock, zeroPair);
    }

    private void refused(ClassBSources sources, String message) {
        assertThatThrownBy(() -> ClassBEvidenceAssembler.assemble(sources))
                .isInstanceOf(InvalidClassBAssembly.class).hasMessageContaining(message);
    }

    @Test void aDeclaredPartAssemblesKeyFreeWithEveryFrozenCaseExcludedAndNoRecord() throws Exception {
        ready(3);
        ClassBAssembly assembly = ClassBEvidenceAssembler.assemble(sources(declaration, null, null, null));
        assertThat(assembly.decision()).isNull();
        assertThat(assembly.decisions()).isEqualTo(ReserveDecisionRecord.zeroPairDecisions(Set.of(WORKFLOW)));
        assertThat(assembly.reserveParts()).isEmpty();
        assertThat(assembly.classBWorkflowNames()).containsExactly(WORKFLOW);
        assertThat(assembly.primary().byCaseArm()).isEmpty();
        assertThat(assembly.primary().excludedCaseIds()).containsExactlyInAnyOrderElementsOf(built.ids);
        assertThat(assembly.primary().requestedQuestionsByCaseId()).containsOnlyKeys(built.ids)
                .containsValue(1);
        assertThat(assembly.primary().excludedReasons()).containsOnlyKeys(built.ids)
                .containsValue(PlacementSidecar.MISSING_ARM_OUTPUT);
        assertThat(assembly.digests().toString()).isNotBlank();
    }

    @Test void aRecordSealOrLockSuppliedWithTheDeclarationIsRefused() throws Exception {
        ready(2);
        Path any = built.root.resolve("any.json");
        refused(sources(declaration, any, null, null), PART_REFUSED);
        refused(sources(declaration, null, any, null), PART_REFUSED);
        refused(sources(declaration, null, null, any), PART_REFUSED);
    }

    @Test void aDeclarationForAnotherExportOrWithAWrongDigestIsRefused() throws Exception {
        ready(2);
        refused(sources(new ZeroPairExports.Declaration("CLASS_B_RESERVE:" + WORKFLOW,
                declaration.exclusionsFile(), declaration.expectedExclusionsSha256()), null, null, null),
                "must declare CLASS_B_PRIMARY");
        refused(sources(new ZeroPairExports.Declaration(ZeroPairClassBFixtures.EXPORT_ID,
                declaration.exclusionsFile(), "0".repeat(64)), null, null, null), "differs from the declared digest");
    }

    @Test void theUndeclaredPathStillDemandsTheRecordSealAndLock() throws Exception {
        ready(2);
        refused(sources(null, null, null, null), "Complete class-B source paths required");
    }

    @Test void theBundleCarrierRefusesADecisionFlagDrawnForTheZeroPairPart() throws Exception {
        ready(2);
        ClassBAssembly assembly = ClassBEvidenceAssembler.assemble(sources(declaration, null, null, null));
        var bundle = FrbEvidenceBundle.assemble(java.util.List.of(), assembly.primary(), java.util.List.of(),
                Set.of(), Set.copyOf(built.ids), Map.of(WORKFLOW, false), assembly.classBWorkflowNames());
        assertThat(bundle.reserveDrawnByWorkflow()).containsExactly(Map.entry(WORKFLOW, false));
        assertThat(bundle.workflowsAwaitingReserve()).isEmpty();
    }
}
