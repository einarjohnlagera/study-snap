package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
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
class ZeroPairReserveProvenanceTest {
    private static final String ID = ZeroPairReserveFixtures.ID;
    private static final String WORKFLOW = ZeroPairReserveFixtures.WORKFLOW;
    @TempDir Path temp;

    @Test void k13ProvenanceVerifiesReserveDeclarationAndHashesItsExclusions() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        Map<String, String> hashes = new LinkedHashMap<>();
        var verified = FrbProvenance.verifyZeroPairs(ready.run(), ready.bundle(),
                List.of(ready.declaration()), List.of(), hashes);
        assertThat(verified).singleElement().satisfies(item -> {
            assertThat(item.exportId()).isEqualTo(ID);
            assertThat(item.scopeIds()).hasSize(3);
        });
        assertThat(hashes).containsEntry("zeroPair[" + ID + "].exclusions",
                ready.declaration().expectedExclusionsSha256());
    }

    @Test void k5UndrawnReserveDeclarationIsRefusedByProvenanceReselection() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var undrawn = new FrbEvidenceBundle(ready.bundle().evidence(),
                ready.bundle().requestedQuestionsByCaseId(), Map.of(WORKFLOW, false), Set.of());
        assertThatThrownBy(() -> FrbProvenance.verifyZeroPairs(ready.run(), undrawn,
                List.of(ready.declaration()), List.of(), new LinkedHashMap<>()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair reserve workflow is not drawn: " + WORKFLOW);
    }

    @Test void k7ReserveSealAndZeroPairDeclarationAreDisjointInProvenance() throws Exception {
        var ready = ZeroPairReserveFixtures.ready(temp, false);
        var seal = new ArmKeySeal.Seal("a".repeat(64), "reserve-key.jsonl", 1L,
                List.of(), "2026-11-16T00:00:00Z", "b".repeat(64), "c".repeat(64), ID);
        assertThatThrownBy(() -> FrbProvenance.verifyZeroPairs(ready.run(), ready.bundle(),
                List.of(ready.declaration()), List.of(seal), new LinkedHashMap<>()))
                .isInstanceOf(ZeroPairExports.InvalidZeroPair.class)
                .hasMessage("Zero-pair export id is also a sealed export");
    }

    @Test void k6AZeroPairPrimaryRefusesAnyReserveDeclarationBeforeOpening() throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, 2, ZeroPairClassBFixtures.FRESH_FAILS);
        var primary = built.declare(built.export(built.root.resolve("primary-zero-out")));
        var reserve = new ZeroPairExports.Declaration(ID, primary.exclusionsFile(),
                primary.expectedExclusionsSha256());
        var frb = built.frb(built.bundle(), List.of(primary, reserve), Map.of());
        assertThatThrownBy(() -> FrbProvenance.verify(built.run, frb))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessage("A reserve zero-pair declaration cannot exist beside a zero-pair class-B primary");
    }

    @Test void zeroPairReserveCannotAlsoHaveASealedReserveProvenanceEntry() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp;
        var fixture = builder.fixture(true, 0);
        Path exclusions = temp.resolve("probe-exclusions.jsonl");
        Files.writeString(exclusions, "{}\n");
        var declaration = new ZeroPairExports.Declaration(ID, exclusions, FreezeRecord.sha256(exclusions));
        var original = fixture.frb();
        var logs = new ResultsPipeline.ProvenanceLogs(original.provenance().primaries(),
                original.provenance().reserves(), List.of(declaration));
        var input = new ResultsPipeline.FrbInput(original.bundle(), original.reserveRecordFile(),
                original.verification(), logs);
        assertThatThrownBy(() -> FrbProvenance.verify(fixture.run(), input))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessage("Reserve locks or logs differ from drawn workflows: [" + WORKFLOW + "]");
    }

    @Test void zeroPairReserveSkipsReserveKindLoopAndReachesPrimaryLogValidation() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp;
        var fixture = builder.fixture(true, 0);
        Path exclusions = temp.resolve("probe-exclusions.jsonl");
        Files.writeString(exclusions, "{}\n");
        var declaration = new ZeroPairExports.Declaration(ID, exclusions, FreezeRecord.sha256(exclusions));
        var original = fixture.frb();
        var logs = new ResultsPipeline.ProvenanceLogs(original.provenance().primaries(),
                Map.of(), List.of(declaration));
        var input = new ResultsPipeline.FrbInput(original.bundle(), original.reserveRecordFile(),
                original.verification(), logs);
        assertThatThrownBy(() -> FrbProvenance.verify(fixture.run(), input))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessage("Access log names an unsupplied lock");
    }
}
