package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The positive end-to-end path of 5h-3b-1c-1: a DRAWN class-B reserve whose export is ZERO-PAIR, beside a SEALED
 * class-B primary, through the PUBLIC FrbBundleAssembler.assemble, the binding and the FULL FrbProvenance.verify.
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks, anchors,
 * ledgers, opens, R28 and audits use S_r. Z_r requires a sealed CLASS_B_PRIMARY; a zero-pair primary refuses every
 * reserve declaration.
 */
class ZeroPairReserveEndToEndTest {
    private static final String WORKFLOW = ZeroPairReserveSealedRunFixtures.WORKFLOW;
    private static final String ID = ZeroPairReserveSealedRunFixtures.ID;
    private static final String ROLE = "zeroPair[" + ID + "].exclusions";
    private static final String RESERVE_LABEL = "reserve." + WORKFLOW;
    @TempDir Path temp;

    @Test void aDrawnZeroPairReserveBesideASealedPrimaryAssemblesBindsAndPassesFullProvenance() throws Exception {
        var built = ZeroPairReserveSealedRunFixtures.build(temp);
        assertThat(built.selection().paired()).isEmpty();
        assertThat(built.selection().excludedArms().keySet()).isEqualTo(built.reserveIds());

        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(built.sources());

        // The reserve part for the zero-pair workflow: no scored fact, width 1, MISSING_ARM_OUTPUT, pinned scope.
        assertThat(assembled.classB().decision().reserveDrawnByWorkflow()).containsEntry(WORKFLOW, true);
        assertThat(assembled.classB().reserveParts()).singleElement().satisfies(part -> {
            assertThat(part.workflow()).isEqualTo(WORKFLOW);
            assertThat(part.frozenReserveCaseIds()).isEqualTo(built.reserveIds());
            assertThat(part.facts().byCaseArm()).isEmpty();
            assertThat(part.facts().excludedCaseIds()).isEqualTo(built.reserveIds());
            assertThat(part.facts().requestedQuestionsByCaseId()).hasSize(ZeroPairReserveSealedRunFixtures.RESERVE_SIZE)
                    .allSatisfy((caseId, width) -> assertThat(width).isEqualTo(1));
            assertThat(part.facts().excludedReasons()).hasSize(ZeroPairReserveSealedRunFixtures.RESERVE_SIZE)
                    .allSatisfy((caseId, reason) -> assertThat(reason).isEqualTo(PlacementSidecar.MISSING_ARM_OUTPUT));
        });
        // The reserve's exclusions role is in the assembled digests, with the file's own digest.
        assertThat(assembled.digests()).containsEntry(ROLE, FreezeRecord.sha256(built.declaration().exclusionsFile()))
                .containsEntry(ROLE, built.declaration().expectedExclusionsSha256());
        // It never reached the class-A zero-pair path.
        assertThat(assembled.zeroPairs()).isEmpty();
        // The bundle carries the reserve cases as drawn, excluded, width 1.
        FrbEvidenceBundle bundle = assembled.bundle();
        assertThat(bundle.reserveDrawnByWorkflow()).containsEntry(WORKFLOW, true);
        assertThat(bundle.evidence().excludedCaseIds()).containsAll(built.reserveIds());
        for (String caseId : built.reserveIds()) {
            assertThat(bundle.requestedQuestionsByCaseId()).containsEntry(caseId, 1);
            assertThat(bundle.evidence().excludedReasons()).containsEntry(caseId, PlacementSidecar.MISSING_ARM_OUTPUT);
        }

        ResultsPipeline.FrbInput frb = built.frb(bundle);
        // provenance.reserves() needs no entry and no lock for the zero-pair reserve.
        assertThat(frb.provenance().reserves()).isEmpty();
        assertThat(built.run().reserves()).containsOnlyKeys(WORKFLOW);

        FrbBundleAssembler.requireBound(assembled, built.run(), frb);
        FrbProvenance.Verified verified = FrbProvenance.verify(built.run(), frb);

        assertThat(verified.zeroPairs()).singleElement().satisfies(item -> {
            assertThat(item.exportId()).isEqualTo(ID);
            assertThat(item.scopeIds()).isEqualTo(built.reserveIds());
        });
        assertThat(verified.hashes()).containsEntry(ROLE, built.declaration().expectedExclusionsSha256())
                .doesNotContainKey(RESERVE_LABEL + ".accessLog")
                .doesNotContainKey(RESERVE_LABEL + ".forPrimary");
        assertThat(verified.hashes().keySet()).noneMatch(key -> key.startsWith(RESERVE_LABEL));
        assertThat(verified.decisions()).anySatisfy(decision -> {
            assertThat(decision.workflow()).isEqualTo(WORKFLOW);
            assertThat(decision.reserveDrawn()).isTrue();
        });
        // Both PRIMARY-only openings (class A, then the sealed class-B primary) were verified.
        assertThat(verified.hashes()).containsKeys("primary.0.accessLog", "primary.1.accessLog");
    }
}
