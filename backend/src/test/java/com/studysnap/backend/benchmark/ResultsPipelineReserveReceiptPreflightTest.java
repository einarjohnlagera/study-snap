package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises the receipt half of the pre-open check with real sealed Stage-1 files and no arm key. */
class ResultsPipelineReserveReceiptPreflightTest {
    @TempDir Path temp;

    @Test void sealedReserveReceiptsMustMatchFrozenCasesAndMappedArms() throws Exception {
        var fixture = ScopedClassBReserveFixtures.build(temp, Map.of());
        String workflow = ScopedClassBReserveFixtures.TIP;
        var source = fixture.sources().get(workflow);
        var baseline = source.get(ScopedClassBReserveFixtures.MINI);
        var candidate = source.get(ScopedClassBReserveFixtures.LUNA);
        var inputs = new ResultsPipeline.ReserveArms(arm(baseline), arm(candidate));
        FreezeRecord freeze = FreezeRecord.load(fixture.freeze());
        Map<String, ResultsPipeline.FrozenCase> reserve = new LinkedHashMap<>();
        for (String line : Files.readAllLines(fixture.reserveManifest())) {
            JsonNode row = IntegritySupport.JSON.readTree(line);
            String id = row.path("fixtureId").asText();
            reserve.put(id, new ResultsPipeline.FrozenCase(row.path("workflow").asText(), null, 1,
                    fixture.hashes().get(id)));
        }
        String hash = FreezeRecord.sha256(fixture.freeze());
        String primarySet = baseline.receipt().caseSetSha256();

        var verified = ResultsPipeline.requireReserveReceipts(workflow, inputs, freeze, reserve, Map.of(),
                hash, primarySet, ScopedClassBReserveFixtures.LUNA);
        assertThat(verified.candidateReceipt().cases()).hasSize(3);

        var wrongArm = new ResultsPipeline.ReserveArms(arm(baseline), arm(baseline));
        assertThatThrownBy(() -> ResultsPipeline.requireReserveReceipts(workflow, wrongArm, freeze,
                reserve, Map.of(), hash, primarySet, ScopedClassBReserveFixtures.LUNA))
                .isInstanceOf(ResultsPipeline.InvalidInput.class);
        reserve.put("reserve-extra", new ResultsPipeline.FrozenCase(workflow, null, 1,
                "b".repeat(64)));
        assertThatThrownBy(() -> ResultsPipeline.requireReserveReceipts(workflow, inputs, freeze,
                reserve, Map.of(), hash, primarySet, ScopedClassBReserveFixtures.LUNA))
                .isInstanceOf(ResultsPipeline.InvalidInput.class);
    }

    private static ResultsPipeline.ArmFiles arm(ScopedClassBReserveFixtures.Source source) {
        return new ResultsPipeline.ArmFiles(source.receiptFile(), source.delivered(),
                source.recheckFile(), source.recheckDirectory());
    }
}
