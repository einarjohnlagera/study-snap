package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the excluded class-A pair whose baseline, but not candidate, fails its frozen rechecks. */
class BaselineFailedExcludedFrbPipelineTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String CASE = "a-three";
    private static final String WORKFLOW = "NOTE_ADAPTIVE";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String FAILURE = "SCHEMA_OR_PARSE";
    private static final String CONFIRMED_T1 = "CONFIRMED_T1";
    private static final String UNSCORABLE = "UNSCORABLE";
    private static final int WIDTH = 2;
    private static final int RECHECKS = 2;
    @TempDir Path temp;

    @Test void reproducedBaselineWithSuccessfulUnscoredCandidateRemainsInconclusive() throws Exception {
        FrbPipelineTest harness = new FrbPipelineTest();
        Field path = FrbPipelineTest.class.getDeclaredField("temp");
        path.setAccessible(true);
        path.set(harness, temp);
        FrbPipelineTest.Fixture fixture = harness.fixture(false, 0, WIDTH, false, false, true);
        ResultsPipeline.FrbRunInput original = fixture.run();
        assertThat(fixture.frb().bundle().evidence().excludedReasons())
                .containsEntry(CASE, "MISSING_ARM_OUTPUT");
        assertThat(FreezeRecord.load(original.freeze()).recheckEligibleFailureClasses()).contains(FAILURE);

        ResultsPipeline.ArmFiles baseline = original.baselineMini();
        ObjectNode receipt = (ObjectNode) JSON.readTree(baseline.receipt().toFile());
        List<String> outputs = new ArrayList<>(Files.readAllLines(baseline.delivered()));
        for (int index = 0; index < receipt.path("cases").size(); index++) {
            ObjectNode row = (ObjectNode) receipt.path("cases").get(index);
            if (!CASE.equals(row.path("id").asText())) continue;
            row.put("state", "FAILED").put("finalSuccess", false).put("firstAttemptClean", false)
                    .put("failureClass", FAILURE);
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                    receipt.path("arm").asText(), row.path("manifestRowSha256").asText(), 0,
                    CaseArmOutcome.State.FAILED, FAILURE, null));
            outputs.set(index, line);
            row.put("deliveredOutputSha256", FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(baseline.delivered(), String.join("\n", outputs) + "\n");
        receipt.put("deliveredOutputsFileSha256", FreezeRecord.sha256(baseline.delivered()));
        JSON.writeValue(baseline.receipt().toFile(), receipt);
        Stage1Receipt failed = Stage1Receipt.read(baseline.receipt());
        Stage1Receipt.CaseRow failedRow = failed.cases().stream()
                .filter(row -> CASE.equals(row.id())).findFirst().orElseThrow();
        assertThat(failedRow.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(failedRow.failureClass()).isEqualTo(FAILURE);

        Path directory = temp.resolve("baseline-rechecks");
        List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
        for (int index = 1; index <= RECHECKS; index++) {
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                    failed.arm(), failedRow.manifestRowSha256(), index,
                    CaseArmOutcome.State.FAILED, FAILURE, null));
            Path output = directory.resolve(CASE).resolve("recheck-" + index)
                    .resolve("delivered-outputs.jsonl");
            Files.createDirectories(output.getParent());
            Files.writeString(output, line + "\n");
            repeats.add(new RecheckReceipt.Repeat(index, FAILURE,
                    RouteVerdictCalculator.Evidence.SCORED, null,
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), FreezeRecord.sha256(output)));
        }
        Path recheckReceipt = directory.resolve("receipt.json");
        new RecheckReceipt(failed.head(), failed.freezeSha256(), failed.arm(), failed.model(),
                Set.of(FAILURE), List.of(new RecheckReceipt.Case(CASE, FAILURE, repeats)),
                failed.caseSetSha256()).write(recheckReceipt);
        ResultsPipeline.ArmFiles changed = new ResultsPipeline.ArmFiles(baseline.receipt(),
                baseline.delivered(), recheckReceipt, directory);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(),
                original.freeze(), original.parameters(), original.mapping(), original.manifests(),
                changed, original.baseline41(), original.candidate(), original.reserves(),
                original.compatibilityReports(), original.headCommitTime(), original.ownerDispositions(),
                original.report(), original.synthetic());
        assertThat(RecheckReceipt.read(recheckReceipt).cases().getFirst().repeats()).hasSize(RECHECKS);
        Stage1Receipt.CaseRow candidateRow = Stage1Receipt.read(run.candidate().receipt()).cases().stream()
                .filter(row -> CASE.equals(row.id())).findFirst().orElseThrow();
        assertThat(candidateRow.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(candidateRow.llmCalls()).extracting(Stage1Receipt.Signal::outcome).contains("SUCCESS");

        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        RouteVerdictCalculator.RouteReport route = result.routes().get(ROUTE);
        RouteVerdictCalculator.WorkflowReport workflow = route.workflows().get(WORKFLOW);
        RouteVerdictCalculator.CaseRecord record = result.caseRecords().get(ROUTE).stream()
                .filter(row -> CASE.equals(row.id())).findFirst().orElseThrow();
        assertThat(record.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(record.baseline().rechecks()).hasSize(RECHECKS);
        assertThat(RouteVerdictCalculator.recheckTreatment(record.baseline(), RECHECKS, false, true))
                .isEqualTo("REPRODUCED");
        assertThat(record.candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(record.candidate().finalFailureClass()).isNull();
        assertThat(RouteVerdictCalculator.recheckTreatment(record.candidate(), RECHECKS, true, true))
                .isEqualTo("UNRESOLVED");
        assertThat(record.baseline().unresolvedQuestions()).isEqualTo(WIDTH);
        assertThat(record.candidate().unresolvedQuestions()).isEqualTo(WIDTH);
        assertThat(record.candidate().unusable()).isFalse();
        assertThat(record.candidate().unattributedFailure()).isFalse();
        assertThat(workflow.candidateOnlyT1()).isZero();
        assertThat(workflow.missingPairs()).isEqualTo(1);
        assertThat(workflow.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(workflow.failedTiers()).isEmpty();
        assertThat(route.failedTiers()).isEmpty();
        assertThat(workflow.inconclusiveTiers()).containsExactlyInAnyOrder(
                RouteVerdictCalculator.Tier.T1, RouteVerdictCalculator.Tier.T2);
        assertThat(route.inconclusiveTiers()).doesNotContain(RouteVerdictCalculator.Tier.T3);
        assertThat(workflow.frb().unresolvedCases()).isEqualTo(1);
        assertThat(workflow.frb().unresolvedReasonsByCaseId()).isNull();
        assertThat(workflow.unresolvedCaseIdsByCause()).containsKeys(CONFIRMED_T1, UNSCORABLE);
        assertThat(workflow.unresolvedCaseIdsByCause().get(CONFIRMED_T1)).containsExactly(CASE);
        assertThat(workflow.unresolvedCaseIdsByCause().get(UNSCORABLE)).containsExactly(CASE);
        assertThat(workflow.causes()).contains(CONFIRMED_T1, UNSCORABLE);

        JsonNode attribution = JSON.readTree(result.report().toFile()).path("systematicAttribution");
        assertThat(attribution).anySatisfy(entry -> {
            assertThat(entry.path("caseId").asText()).isEqualTo(CASE);
            assertThat(entry.path("armRole").asText()).isEqualTo("BASELINE");
            assertThat(entry.path("treatment").asText()).isEqualTo("REPORTED_BASELINE");
        });
        assertThat(attribution).noneSatisfy(entry -> {
            assertThat(entry.path("caseId").asText()).isEqualTo(CASE);
            assertThat(entry.path("armRole").asText()).isEqualTo("CANDIDATE");
        });
    }
}
