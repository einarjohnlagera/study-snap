package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** File-backed FRB reporting checks using the synthetic end-to-end fixture. */
class SystematicAttributionReportTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String CASE = "a-one";
    private static final String EXCLUDED_CASE = "a-three";
    private static final String WORKFLOW = "NOTE_ADAPTIVE";
    private static final String STUDY_TIP = "STUDY_TIP";
    private static final String TIP_CASE = "tip";
    private static final String WORKFLOW_FIELD = "workflow";
    private static final String FIXTURE_PREFIX = "fixture-";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String FIELD = "systematicAttribution";
    private static final String BASELINE = "BASELINE";
    private static final String CANDIDATE = "CANDIDATE";
    private static final String MODEL = "MODEL_FAILURE";
    private static final String OPERATIONAL = "OPERATIONAL_SIGNAL";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String HTTP = "HTTP_ERROR";
    private static final String EMPTY_OUTPUT = "EMPTY_DELIVERED_OUTPUT";
    private static final String SUCCESS = "SUCCESS";
    private static final String SHARED_SYSTEMATIC = "SHARED_SYSTEMATIC";
    private static final String SHARED_OPERATIONAL = "SHARED_OPERATIONAL";
    private static final String ATTRIBUTION_FIELD = "attribution";
    private static final String TREATMENT_FIELD = "treatment";
    private static final String FLAGS_FIELD = "flags";
    private static final String REPORTED_BASELINE = "REPORTED_BASELINE";
    private static final String COUNTED = "COUNTED";
    private static final String UNATTRIBUTED = "UNATTRIBUTED";
    @TempDir Path temp;
    private static final class MissingAttribution extends AssertionError {
        MissingAttribution(String message) { super(message); }
    }

    private FrbPipelineTest.Fixture fixture() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = Files.createTempDirectory(temp, FIXTURE_PREFIX);
        return builder.fixture(false, 0);
    }

    private FrbPipelineTest.Fixture excludedFixture() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = Files.createTempDirectory(temp, FIXTURE_PREFIX);
        return builder.fixture(false, 0, 2, false, false, true);
    }

    private static void fail(ResultsPipeline.ArmFiles arm, String failure, String outcome, int status)
            throws Exception {
        fail(arm, CASE, failure, outcome, status);
    }

    private static void fail(ResultsPipeline.ArmFiles arm, String caseId,
            String failure, String outcome, int status) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        List<String> lines = new ArrayList<>(Files.readAllLines(arm.delivered()));
        for (int index = 0; index < receipt.path("cases").size(); index++) {
            ObjectNode row = (ObjectNode) receipt.path("cases").get(index);
            if (!caseId.equals(row.path("id").asText())) continue;
            row.put("state", "FAILED").put("finalSuccess", false)
                    .put("firstAttemptClean", false).put("failureClass", failure);
            ArrayNode calls = (ArrayNode) row.path("llmCalls");
            ((ObjectNode) calls.get(0)).put("outcome", outcome).put("httpStatus", status);
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(caseId,
                    row.path(WORKFLOW_FIELD).asText(),
                    receipt.path("arm").asText(), row.path("manifestRowSha256").asText(), 0,
                    CaseArmOutcome.State.FAILED, failure, null));
            lines.set(index, line);
            row.put("deliveredOutputSha256", FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(arm.delivered(), String.join("\n", lines) + "\n");
        receipt.put("deliveredOutputsFileSha256", FreezeRecord.sha256(arm.delivered()));
        JSON.writeValue(arm.receipt().toFile(), receipt);
    }

    private static JsonNode report(FrbPipelineTest.Fixture fixture) throws Exception {
        ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        return JSON.readTree(fixture.run().report().toFile());
    }

    private static JsonNode entry(JsonNode report, String role) {
        return entry(report, CASE, role);
    }

    private static JsonNode entry(JsonNode report, String caseId, String role) {
        for (JsonNode item : report.path(FIELD))
            if (caseId.equals(item.path("caseId").asText()) && role.equals(item.path("armRole").asText()))
                return item;
        throw new MissingAttribution("Missing attribution for " + caseId + " " + role);
    }

    @Test void emptySectionIsOmittedAndExistingPassVerdictStaysPass() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.PASS);
        assertThat(JSON.readTree(result.report().toFile()).has(FIELD)).isFalse();
        assertThat(ReportRecomputation.recompute(fixture.run(), fixture.frb()))
                .isEqualTo(result.routes());
    }

    @Test void candidateModelIsCountedAndBaselineIsAbsent() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        fail(fixture.run().candidate(), PARSE, PARSE, 200);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        JsonNode report = JSON.readTree(result.report().toFile());
        assertThat(report.path(FIELD)).hasSize(1);
        JsonNode candidate = entry(report, CANDIDATE);
        assertThat(candidate.path(WORKFLOW_FIELD).asText()).isEqualTo(WORKFLOW);
        assertThat(candidate.path(ATTRIBUTION_FIELD).asText()).isEqualTo(MODEL);
        assertThat(candidate.path(TREATMENT_FIELD).asText()).isEqualTo(COUNTED);
        assertThat(candidate.path(FLAGS_FIELD).isArray()).isTrue();
        assertThat(candidate.path(FLAGS_FIELD)).isEmpty();
        assertThat(ReportRecomputation.recompute(fixture.run(), fixture.frb()))
                .isEqualTo(result.routes());
    }

    @Test void baselineModelIsReportedButNeverCounted() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        fail(fixture.run().baselineMini(), PARSE, PARSE, 200);
        JsonNode report = report(fixture);
        assertThat(report.path(FIELD)).hasSize(1);
        JsonNode baseline = entry(report, BASELINE);
        assertThat(baseline.path(ATTRIBUTION_FIELD).asText()).isEqualTo(MODEL);
        assertThat(baseline.path(TREATMENT_FIELD).asText()).isEqualTo(REPORTED_BASELINE);
        assertThat(baseline.path(FLAGS_FIELD)).isEmpty();
    }

    @Test void excludedBaselineUsesOriginalReceiptBeforeArmOverwrite() throws Exception {
        FrbPipelineTest.Fixture fixture = excludedFixture();
        fail(fixture.run().baselineMini(), EXCLUDED_CASE, PARSE, PARSE, 200);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        JsonNode baseline = entry(JSON.readTree(result.report().toFile()), EXCLUDED_CASE, BASELINE);
        assertThat(baseline.path(ATTRIBUTION_FIELD).asText()).isEqualTo(MODEL);
        assertThat(baseline.path(TREATMENT_FIELD).asText()).isEqualTo(REPORTED_BASELINE);
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
    }

    @Test void classBOutputFailureIsAlsoReportedAndCounted() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        fail(fixture.run().baseline41(), TIP_CASE, EMPTY_OUTPUT, SUCCESS, 200);
        fail(fixture.run().candidate(), TIP_CASE, EMPTY_OUTPUT, SUCCESS, 200);
        JsonNode report = report(fixture);
        assertThat(entry(report, TIP_CASE, BASELINE).path(TREATMENT_FIELD).asText())
                .isEqualTo(REPORTED_BASELINE);
        JsonNode candidate = entry(report, TIP_CASE, CANDIDATE);
        assertThat(candidate.path(WORKFLOW_FIELD).asText()).isEqualTo(STUDY_TIP);
        assertThat(candidate.path(ATTRIBUTION_FIELD).asText()).isEqualTo(MODEL);
        assertThat(candidate.path(TREATMENT_FIELD).asText()).isEqualTo(COUNTED);
    }

    @Test void bothModelArmsReceiveSharedSystematicOnly() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        fail(fixture.run().baselineMini(), PARSE, PARSE, 200);
        fail(fixture.run().candidate(), PARSE, PARSE, 200);
        JsonNode report = report(fixture);
        assertThat(report.path(FIELD)).hasSize(2);
        assertThat(entry(report, BASELINE).path(FLAGS_FIELD)).hasSize(1);
        assertThat(entry(report, CANDIDATE).path(FLAGS_FIELD)).hasSize(1);
        assertThat(entry(report, BASELINE).path(FLAGS_FIELD).get(0).asText()).isEqualTo(SHARED_SYSTEMATIC);
        assertThat(entry(report, CANDIDATE).path(FLAGS_FIELD).get(0).asText()).isEqualTo(SHARED_SYSTEMATIC);
        assertThat(entry(report, BASELINE).path(TREATMENT_FIELD).asText()).isEqualTo(REPORTED_BASELINE);
        assertThat(entry(report, CANDIDATE).path(TREATMENT_FIELD).asText()).isEqualTo(COUNTED);
    }

    @Test void bothOperationalArmsReceiveSharedOperationalOnly() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        fail(fixture.run().baselineMini(), HTTP, HTTP, 503);
        fail(fixture.run().candidate(), HTTP, HTTP, 503);
        JsonNode report = report(fixture);
        assertThat(report.path(FIELD)).hasSize(2);
        assertThat(entry(report, BASELINE).path(ATTRIBUTION_FIELD).asText()).isEqualTo(OPERATIONAL);
        assertThat(entry(report, CANDIDATE).path(ATTRIBUTION_FIELD).asText()).isEqualTo(OPERATIONAL);
        assertThat(entry(report, BASELINE).path(FLAGS_FIELD).get(0).asText()).isEqualTo(SHARED_OPERATIONAL);
        assertThat(entry(report, CANDIDATE).path(FLAGS_FIELD).get(0).asText()).isEqualTo(SHARED_OPERATIONAL);
        assertThat(entry(report, CANDIDATE).path(TREATMENT_FIELD).asText()).isEqualTo(UNATTRIBUTED);
    }

    @Test void mixedAttributionsHaveNoSharedFlagAndUnknownIsUnattributed() throws Exception {
        FrbPipelineTest.Fixture mixed = fixture();
        fail(mixed.run().baselineMini(), HTTP, HTTP, 503);
        fail(mixed.run().candidate(), PARSE, PARSE, 200);
        JsonNode mixedReport = report(mixed);
        assertThat(entry(mixedReport, BASELINE).path(FLAGS_FIELD)).isEmpty();
        assertThat(entry(mixedReport, CANDIDATE).path(FLAGS_FIELD)).isEmpty();
        FrbPipelineTest.Fixture unknown = fixture();
        fail(unknown.run().baselineMini(), HTTP, HTTP, 401);
        fail(unknown.run().candidate(), HTTP, HTTP, 401);
        JsonNode unknownReport = report(unknown);
        assertThat(entry(unknownReport, BASELINE).path(ATTRIBUTION_FIELD).asText()).isEqualTo(UNKNOWN);
        assertThat(entry(unknownReport, BASELINE).path(TREATMENT_FIELD).asText())
                .isEqualTo(REPORTED_BASELINE);
        assertThat(entry(unknownReport, CANDIDATE).path(ATTRIBUTION_FIELD).asText()).isEqualTo(UNKNOWN);
        assertThat(entry(unknownReport, CANDIDATE).path(TREATMENT_FIELD).asText()).isEqualTo(UNATTRIBUTED);
        assertThat(entry(unknownReport, BASELINE).path(FLAGS_FIELD)).isEmpty();
        assertThat(entry(unknownReport, CANDIDATE).path(FLAGS_FIELD)).isEmpty();
        FrbPipelineTest.Fixture oneArm = fixture();
        fail(oneArm.run().candidate(), HTTP, HTTP, 503);
        JsonNode oneArmReport = report(oneArm);
        assertThat(oneArmReport.path(FIELD)).hasSize(1);
        assertThat(entry(oneArmReport, CANDIDATE).path(FLAGS_FIELD).isArray()).isTrue();
        assertThat(entry(oneArmReport, CANDIDATE).path(FLAGS_FIELD)).isEmpty();
    }

    /** Release-session audit addition (U5-c2): the U5-c1 fail-closed guard puts a COMPLETE candidate row with NO SUCCESS
     *  call into u; the report must show it (attribution NOT_FAILED, treatment UNATTRIBUTED), or u would contain a case the
     *  report cannot explain. */
    @Test void failClosedCompleteRowWithoutSuccessIsReportedAsUnattributed() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        ObjectNode receipt = (ObjectNode) JSON.readTree(fixture.run().candidate().receipt().toFile());
        for (JsonNode row : receipt.path("cases"))
            if (CASE.equals(row.path("id").asText()))
                ((ObjectNode) row.path("llmCalls").get(0)).put("outcome", "HTTP_ERROR").put("httpStatus", 503);
        JSON.writeValue(fixture.run().candidate().receipt().toFile(), receipt);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        JsonNode candidate = entry(JSON.readTree(result.report().toFile()), CANDIDATE);
        assertThat(candidate.path(ATTRIBUTION_FIELD).asText()).isEqualTo("NOT_FAILED");
        assertThat(candidate.path(TREATMENT_FIELD).asText()).isEqualTo(UNATTRIBUTED);
        assertThat(ReportRecomputation.recompute(fixture.run(), fixture.frb())).isEqualTo(result.routes());
    }
}
