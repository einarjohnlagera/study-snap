package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Offline producer-to-FRB coverage for AX-1c recovered parse classification. */
class RecoveredParseFrbPipelineTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String MODEL = "gpt-6-luna";
    private static final String KEY = "offline-fake-key";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String CASE = "a-one";
    private static final String OTHER = "a-two";
    private static final String MINI = "BASELINE_MINI";
    private static final String LUNA = "LUNA";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String SUCCESS = "SUCCESS";
    private static final String COMPONENT = "RECOVERED_PARSE";
    private static final String QUESTIONS = "questions";
    private static final String OUTPUT_TEXT = "output_text";
    private static final String MEMBRANE = "Membrane";
    private static final String BIOLOGY = "Biology";
    private static final String CASES_FIELD = "cases";
    private static final String ID_FIELD = "id";
    private static final String MANIFEST_HASH_FIELD = "manifestRowSha256";
    private static final String DELIVERED_HASH_FIELD = "deliveredOutputSha256";
    private static final String CALLS_FIELD = "llmCalls";
    private static final String OUTCOME_FIELD = "outcome";
    private static final String ATTEMPT_FIELD = "attempt";
    private static final String LATENCY_FIELD = "latencyMs";
    private static final String STATUS_FIELD = "httpStatus";
    private static final String GROUP_FIELD = "groupId";
    private static final String FIRST_CLEAN_FIELD = "firstAttemptClean";
    private static final String FINAL_SUCCESS_FIELD = "finalSuccess";
    private static final String SEQ_ONE = "-seq-1";
    private static final BigDecimal PRICE = BigDecimal.ONE;
    @TempDir Path temp;

    private enum Shape { WRAPPER, CONSISTENCY }
    private enum Placement { CANDIDATE, BASELINE, BOTH }

    @Test void untouchedFixturePassesWithNoRecoveredParse() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertPair(result, RouteVerdictCalculator.Verdict.PASS, 0, 0, 0);
        assertThat(caseRecord(result, CASE).baseline().t3Components()).isEmpty();
        assertThat(caseRecord(result, CASE).candidate().t3Components()).isEmpty();
    }

    @Test void wrapperRetryOnCandidateFailsT3() throws Exception { assertShape(Shape.WRAPPER, Placement.CANDIDATE); }
    @Test void consistencyRetryOnCandidateFailsT3() throws Exception { assertShape(Shape.CONSISTENCY, Placement.CANDIDATE); }
    @Test void wrapperRetryOnBaselinePassesT3() throws Exception { assertShape(Shape.WRAPPER, Placement.BASELINE); }
    @Test void consistencyRetryOnBaselinePassesT3() throws Exception { assertShape(Shape.CONSISTENCY, Placement.BASELINE); }
    @Test void wrapperRetryOnBothArmsPassesT3() throws Exception { assertShape(Shape.WRAPPER, Placement.BOTH); }
    @Test void consistencyRetryOnBothArmsPassesT3() throws Exception { assertShape(Shape.CONSISTENCY, Placement.BOTH); }

    @Test void wrapperRetryProducerFactsAlsoDriveTheFrbVerdict() throws Exception {
        // Deliberately allow the producer row through without preflight assertions: M2 must
        // change the FRB verdict as well as failing the separate producer preflight.
        Stage1Receipt.CaseRow produced = produce(Shape.WRAPPER, false);
        FrbPipelineTest.Fixture fixture = fixture();
        transplant(fixture.run().candidate().receipt(), produced);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertPair(result, RouteVerdictCalculator.Verdict.FAIL, 1, 0, 0);
        assertThat(caseRecord(result, CASE).candidate().t3Components()).containsExactly(COMPONENT);
    }

    @Test void syntheticParseOnlyAtAttemptTwoDoesNotAddRecoveredParse() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        ObjectNode receipt = (ObjectNode) JSON.readTree(fixture.run().candidate().receipt().toFile());
        ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(0);
        ArrayNode calls = (ArrayNode) row.path(CALLS_FIELD);
        calls.addObject().put(OUTCOME_FIELD, PARSE).put(ATTEMPT_FIELD, 2).put(LATENCY_FIELD, 1)
                .put(STATUS_FIELD, 200).put(GROUP_FIELD, CASE + SEQ_ONE);
        row.put(FIRST_CLEAN_FIELD, false);
        JSON.writeValue(fixture.run().candidate().receipt().toFile(), receipt);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertPair(result, RouteVerdictCalculator.Verdict.PASS, 0, 0, 0);
        assertThat(caseRecord(result, CASE).candidate().t3Components()).isEmpty();
    }

    @Test void syntheticCleanFirstAttemptDoesNotAddRecoveredParse() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        ObjectNode receipt = (ObjectNode) JSON.readTree(fixture.run().candidate().receipt().toFile());
        ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(0);
        ArrayNode calls = (ArrayNode) row.path(CALLS_FIELD);
        calls.addObject().put(OUTCOME_FIELD, PARSE).put(ATTEMPT_FIELD, 1).put(LATENCY_FIELD, 1)
                .put(STATUS_FIELD, 200).put(GROUP_FIELD, CASE + SEQ_ONE);
        row.put(FIRST_CLEAN_FIELD, true);
        JSON.writeValue(fixture.run().candidate().receipt().toFile(), receipt);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertPair(result, RouteVerdictCalculator.Verdict.PASS, 0, 0, 0);
        assertThat(caseRecord(result, CASE).candidate().t3Components()).isEmpty();
    }

    @Test void failedOriginalParseHasNoRecoveredParseAtArmLevel() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture();
        Path receiptFile = fixture.run().candidate().receipt();
        ObjectNode receipt = (ObjectNode) JSON.readTree(receiptFile.toFile());
        ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(0);
        String rowHash = row.path(MANIFEST_HASH_FIELD).asText();
        row.put("state", "FAILED").put(FINAL_SUCCESS_FIELD, false).put(FIRST_CLEAN_FIELD, false)
                .put("failureClass", PARSE);
        ArrayNode calls = (ArrayNode) row.path(CALLS_FIELD);
        calls.removeAll();
        calls.addObject().put(OUTCOME_FIELD, PARSE).put(ATTEMPT_FIELD, 1).put(LATENCY_FIELD, 1)
                .put(STATUS_FIELD, 200).put(GROUP_FIELD, CASE + SEQ_ONE);
        List<String> outputs = Files.readAllLines(fixture.run().candidate().delivered());
        String failed = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, NOTE, LUNA,
                rowHash, 0, CaseArmOutcome.State.FAILED, PARSE, null));
        row.put(DELIVERED_HASH_FIELD, FreezeRecord.sha256(failed.getBytes(StandardCharsets.UTF_8)));
        outputs.set(0, failed);
        Files.write(fixture.run().candidate().delivered(), outputs);
        receipt.put("deliveredOutputsFileSha256", FreezeRecord.sha256(fixture.run().candidate().delivered()));
        JSON.writeValue(receiptFile.toFile(), receipt);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(caseRecord(result, CASE).candidate().t3Components()).doesNotContain(COMPONENT);
    }

    private void assertShape(Shape shape, Placement placement) throws Exception {
        Stage1Receipt.CaseRow produced = produce(shape);
        FrbPipelineTest.Fixture fixture = fixture();
        if (placement != Placement.BASELINE) transplant(fixture.run().candidate().receipt(), produced);
        if (placement != Placement.CANDIDATE) transplant(fixture.run().baselineMini().receipt(), produced);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        boolean candidate = placement != Placement.BASELINE;
        boolean baseline = placement != Placement.CANDIDATE;
        assertPair(result, candidate && !baseline ? RouteVerdictCalculator.Verdict.FAIL
                : RouteVerdictCalculator.Verdict.PASS, candidate && !baseline ? 1 : 0,
                baseline && !candidate ? 1 : 0, baseline && candidate ? 1 : 0);
        RouteVerdictCalculator.CaseRecord first = caseRecord(result, CASE);
        assertThat(first.candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.SCORED);
        assertThat(first.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.SCORED);
        assertThat(first.candidate().t3Components()).isEqualTo(candidate ? java.util.Set.of(COMPONENT) : java.util.Set.of());
        assertThat(first.baseline().t3Components()).isEqualTo(baseline ? java.util.Set.of(COMPONENT) : java.util.Set.of());
    }

    private Stage1Receipt.CaseRow produce(Shape shape) throws Exception {
        return produce(shape, true);
    }

    private Stage1Receipt.CaseRow produce(Shape shape, boolean preflight) throws Exception {
        ClassACaseManifest.Source source = new ClassACaseManifest.Source("Cells", "Cells have membranes.",
                "Cells contain a membrane.", List.of(MEMBRANE), List.of("cells"), BIOLOGY, BIOLOGY,
                null, LearnerLevel.COLLEGE);
        ClassACaseManifest.Case item = new ClassACaseManifest.Case(CASE,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE, "synthetic", LearnerLevel.COLLEGE,
                null, BIOLOGY, false, List.of(source), 5, null, false);
        AbstractClassAAdapter adapter = (AbstractClassAAdapter) ClassAAdapters.from(item);
        OfflineRetryStubFactory transport = shape == Shape.WRAPPER
                ? new OfflineRetryStubFactory(true) : new OfflineConsistencyStubFactory();
        StageRunner.RunInput input = new StageRunner.RunInput(MODEL, KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN),
                Map.of(adapter.cellId(), new ForecastReservation(1_000, 1_000, PRICE, PRICE, PRICE)),
                PRICE, PRICE, null, Files.createDirectory(temp.resolve("producer-" + shape)));
        StageRunner.RunSummary run = StageRunner.run(input, transport, List.of(adapter));
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "hash", "head"),
                LUNA, MODEL, StageCapLedger.Stage.STAGE_1, Instant.EPOCH, "case-set",
                Map.of(CASE, "row-hash"), Map.of(CASE, NOTE), run);
        Stage1Receipt.CaseRow row = receipt.cases().getFirst();
        if (preflight) {
            assertThat(row.llmCalls()).extracting(Stage1Receipt.Signal::outcome).containsExactly(PARSE, SUCCESS);
            assertThat(row.llmCalls()).extracting(Stage1Receipt.Signal::attempt)
                    .containsExactly(1, shape == Shape.WRAPPER ? 2 : 1);
            assertThat(row.llmCalls()).extracting(Stage1Receipt.Signal::groupId)
                .containsExactly(CASE + SEQ_ONE, shape == Shape.WRAPPER ? CASE + SEQ_ONE : CASE + "-cretry-1");
            assertThat(row.firstAttemptClean()).isFalse();
            assertThat(row.finalSuccess()).isTrue();
            assertThat(row.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertThat(row.failureEvidence()).isNull();
        }
        return row;
    }

    private FrbPipelineTest.Fixture fixture() throws Exception {
        Path base = Files.createTempDirectory(temp, "frb-");
        FrbPipelineTest pipeline = new FrbPipelineTest();
        pipeline.temp = base;
        return pipeline.fixture(false, 0);
    }

    private static void transplant(Path receiptFile, Stage1Receipt.CaseRow producer) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(receiptFile.toFile());
        ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(0);
        assertThat(row.path(ID_FIELD).asText()).isEqualTo(CASE);
        JsonNode original = row.deepCopy();
        row.set(CALLS_FIELD, JSON.valueToTree(producer.llmCalls()));
        row.put(FIRST_CLEAN_FIELD, producer.firstAttemptClean());
        row.put(FINAL_SUCCESS_FIELD, producer.finalSuccess());
        for (String retained : List.of(ID_FIELD, MANIFEST_HASH_FIELD, DELIVERED_HASH_FIELD,
                "conservativeUsd", "billedUsd", "attempt1BodyHashes"))
            assertThat(row.path(retained)).isEqualTo(original.path(retained));
        JSON.writeValue(receiptFile.toFile(), receipt);
    }

    private static void assertPair(ResultsPipeline.Result result, RouteVerdictCalculator.Verdict verdict,
            int candidateOnly, int baselineOnly, int shared) {
        RouteVerdictCalculator.RouteReport route = result.routes().get(ROUTE);
        RouteVerdictCalculator.WorkflowReport workflow = route.workflows().get(NOTE);
        assertThat(route.verdict()).isEqualTo(verdict);
        assertThat(route.failedTiers().contains(RouteVerdictCalculator.Tier.T3))
                .isEqualTo(verdict == RouteVerdictCalculator.Verdict.FAIL);
        assertThat(workflow.candidateOnlyT3()).isEqualTo(candidateOnly);
        assertThat(workflow.baselineOnlyT3()).isEqualTo(baselineOnly);
        assertThat(workflow.sharedT3()).isEqualTo(shared);
        RouteVerdictCalculator.CaseRecord other = caseRecord(result, OTHER);
        assertThat(other.baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.SCORED);
        assertThat(other.candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.SCORED);
        assertThat(other.baseline().t3Components()).isEmpty();
        assertThat(other.candidate().t3Components()).isEmpty();
    }

    private static RouteVerdictCalculator.CaseRecord caseRecord(ResultsPipeline.Result result, String id) {
        return result.caseRecords().get(ROUTE).stream().filter(row -> row.id().equals(id))
                .findFirst().orElseThrow();
    }

    // Private copies of ClassAWorkflowAdaptersTest's StubFactory and ConsistencyStubFactory.
    private static class OfflineRetryStubFactory implements ClientHttpRequestFactory {
        final List<byte[]> forwarded = new ArrayList<>();
        private final boolean badFirst;
        OfflineRetryStubFactory(boolean badFirst) { this.badFirst = badFirst; }
        @Override public MockClientHttpRequest createRequest(java.net.URI uri, HttpMethod method) {
            assertThat(uri.getHost()).isEqualTo("offline.invalid");
            return new MockClientHttpRequest(method, uri) {
                @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() throws IOException {
                    byte[] body = getBodyAsBytes();
                    assertThat(java.util.Arrays.equals(body, ArmAssertingInterceptor.inFlightRequestBody())).isTrue();
                    forwarded.add(body.clone());
                    JsonNode request = JSON.readTree(body);
                    String response = badFirst && forwarded.size() == 1 ? first(request) : valid(request);
                    return new MockClientHttpResponse(response.getBytes(StandardCharsets.UTF_8), 200);
                }
            };
        }
        String first(JsonNode body) { return "{\"output_text\":\"broken\",\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}"; }
        String valid(JsonNode body) throws IOException {
            int count = body.path("text").path("format").path("schema").path("properties")
                    .path(QUESTIONS).path("minItems").asInt(5);
            ObjectNode payload = JSON.createObjectNode();
            ArrayNode questions = payload.putArray(QUESTIONS);
            for (int index = 0; index < count; index++) {
                ObjectNode question = questions.addObject();
                question.put("question", "Synthetic generated question " + forwarded.size() + "-" + index + "?");
                question.putArray("choices").add("Correct").add("Wrong B").add("Wrong C").add("Wrong D");
                question.put("answer", "A");
                question.put("explanation", "Correct is supported by the synthetic note.");
                question.put("concept", MEMBRANE);
                question.put("keyConcept", MEMBRANE);
            }
            ObjectNode response = JSON.createObjectNode();
            response.put(OUTPUT_TEXT, JSON.writeValueAsString(payload));
            response.putObject("usage").put("input_tokens", 100).put("output_tokens", 100);
            return JSON.writeValueAsString(response);
        }
    }

    private static final class OfflineConsistencyStubFactory extends OfflineRetryStubFactory {
        OfflineConsistencyStubFactory() { super(false); }
        @Override String valid(JsonNode request) throws IOException {
            ObjectNode response = (ObjectNode) JSON.readTree(super.valid(request));
            if (!request.path("text").path("format").path("name").asText().endsWith("_consistency_retry")) {
                ObjectNode payload = (ObjectNode) JSON.readTree(response.path(OUTPUT_TEXT).asText());
                ObjectNode question = (ObjectNode) payload.path(QUESTIONS).get(0);
                question.putArray("choices").add("12 cm").add("15 cm").add("18 cm").add("21 cm");
                question.put("answer", "A");
                question.put("explanation", "The length is 15 cm.");
                response.put(OUTPUT_TEXT, JSON.writeValueAsString(payload));
            }
            return JSON.writeValueAsString(response);
        }
    }
}
