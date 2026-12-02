package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.repository.ExamQuestionPoolRepository;
import com.studysnap.backend.repository.QuickReviewSessionRepository;
import com.studysnap.backend.service.StudyPackGenerationContextResolver;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** Offline production fan-out and key guards for preregistration sections 3, 5, 6 and 7. */
class FanOutClassAAdaptersTest {
    private static final String MODEL = "gpt-6-luna";
    private static final String KEY = "offline-fake-key";
    private static final String MEMBRANE = "Membrane";
    private static final String BIOLOGY = "Biology";
    private static final String QUESTIONS = "questions";
    private static final String OUTPUT_TEXT = "output_text";
    private static final String INPUT_TOKENS = "input_tokens";
    private static final String OUTPUT_TOKENS = "output_tokens";
    private static final String BATCH_ONE = "-batch-1";
    private static final String BATCH_TWO = "-batch-2";
    private static final String SEQUENTIAL_ONE = "-seq-1";
    private static final String CONSISTENCY_SUFFIX = "_consistency_retry";
    private static final String CRETRY_ONE = "-cretry-1";
    private static final String CRETRY_TWO = "-cretry-2";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String RULE_CONSISTENCY_UNSEPARATED = "rule=CONSISTENCY_UNSEPARATED";
    private static final String HTTP_503_TERMINAL = "HTTP_ERROR:503";
    private static final String TERMINALS_TOKEN = "terminals=";
    private static final String RETRIES_ONE = "retries=1";
    private static final BigDecimal PRICE = BigDecimal.ONE;
    private final ObjectMapper json = new ObjectMapper();
    @TempDir Path tempDir;

    @Test void leanDirectOneAndTwoSourceCallsAndKeys() throws Exception {
        assertLean(ClassACaseManifest.Subgroup.DIRECT, 1, 2);
        assertLean(ClassACaseManifest.Subgroup.DIRECT, 2, 4);
    }

    @Test void leanLongPoolCallsAndKeys() throws Exception {
        assertLean(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1, 2);
    }

    @Test void leanBoardPoolCallsAndKeys() throws Exception {
        assertLean(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1, 2);
    }

    private void assertLean(ClassACaseManifest.Subgroup subgroup, int sources, int calls) throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(subgroup, sources), 2);
        StubFactory transport = new StubFactory(Set.of(), Set.of());
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(adapter.signals()).hasSize(calls);
        assertThat(transport.forwarded).hasSize(calls);
        assertThat(outcome.attempts()).hasSize(calls);
        assertThat(outcome.firstAttemptClean()).isTrue();
        assertThat(outcome.attempts().stream().map(AttemptOutcome::generationId).distinct()).hasSize(calls);
        assertThat(adapter.deliveredQuestions()).hasSize(adapter.item.requestedQuestionCount());
        assertThat(adapter.deliveredContent()).isSameAs(adapter.deliveredQuestions());
        assertThat(adapter.deliveredQuestions()).allSatisfy(question ->
                assertThat(question.getCorrectIndex() != null || question.getCorrectIndices() != null)
                        .as("persisted delivered question has an answer key").isTrue());
        for (byte[] body : transport.forwarded) {
            JsonNode request = json.readTree(body);
            assertThat(request.path("model").asText()).isEqualTo(MODEL);
            assertThat(request.has("max_output_tokens")).isFalse();
            assertThat(request.has("temperature")).isFalse();
            assertThat(request.has("reasoning")).isFalse();
            assertThat(adapter.requestBodyDigests()).contains(ArmAssertingInterceptor.digest(body));
        }
        assertThat(adapter.signals()).allSatisfy(signal -> {
            assertThat(signal.operation()).isEqualTo(subgroup == ClassACaseManifest.Subgroup.BOARD_EXAM_POOL
                    ? "note_lib_board_exam" : "note_lib_long_exam");
            assertThat(signal.route()).isEqualTo("INTERACTIVE_QUIZ");
            assertThat(signal.model()).isEqualTo(MODEL);
        });
        if (subgroup != ClassACaseManifest.Subgroup.BOARD_EXAM_POOL) {
            assertThat(adapter.signals()).allSatisfy(signal ->
                    assertThat(signal.batchId()).startsWith(adapter.id() + "-batch-"));
            assertThat(adapter.harness().batchExecutor().submissions()).isEqualTo(calls);
            assertThat(transport.forwardedByBatch.get(adapter.id() + BATCH_ONE).stream()
                    .map(body -> new String(body, StandardCharsets.UTF_8))).allSatisfy(body ->
                    assertThat(body).contains("first half of the material"));
            assertThat(transport.forwardedByBatch.get(adapter.id() + BATCH_TWO).stream()
                    .map(body -> new String(body, StandardCharsets.UTF_8))).allSatisfy(body ->
                    assertThat(body).contains("second half of the material"));
        }
        verify(adapter.harness().mocked(StudyPackGenerationContextResolver.class), atLeastOnce())
                .resolveForStudyPack(any(), any());
        if (subgroup == ClassACaseManifest.Subgroup.DIRECT)
            verify(adapter.harness().mocked(QuickReviewSessionRepository.class), atLeastOnce()).save(any());
        else verify(adapter.harness().mocked(ExamQuestionPoolRepository.class), atLeastOnce()).save(any());
    }

    @Test void singleWorkerKeepsBatchOneRetrySeparateFromBatchTwo() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(1), Set.of()));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + BATCH_ONE, adapter.id() + BATCH_ONE,
                        adapter.id() + BATCH_TWO);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 2, 1);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
    }

    @Test void parallelWorkersKeepBatchOneRetrySeparateFromBatchTwo() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(1), Set.of()));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_ONE)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(1, 2);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_TWO)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(1);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
    }

    @Test void secondBatchRetryStaysInSecondGroup() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1), 2);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(2), Set.of()));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_ONE)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(1);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_TWO)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(1, 2);
        assertThat(outcome.firstAttemptClean()).isFalse();
    }

    @Test void failedSecondBatchSalvagesWithDistinctSequentialGroup() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(2)));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_ONE)).toList()).hasSize(1);
        assertThat(outcome.attempts().stream().filter(attempt ->
                attempt.generationId().equals(adapter.id() + BATCH_TWO)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(1, 2);
        assertThat(outcome.attempts().getLast().generationId()).isEqualTo(adapter.id() + SEQUENTIAL_ONE);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
    }

    @Test void bothFailedBatchesUseFullSequentialFallback() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(1, 2)));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + BATCH_ONE, adapter.id() + BATCH_ONE,
                        adapter.id() + BATCH_TWO, adapter.id() + BATCH_TWO,
                        adapter.id() + SEQUENTIAL_ONE);
        assertThat(outcome.firstAttemptClean()).isFalse();
    }

    @Test void boardPoolTwoSequentialCallsAndRetryOnlyFirst() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(0), Set.of()));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + SEQUENTIAL_ONE, adapter.id() + SEQUENTIAL_ONE,
                        adapter.id() + "-seq-2");
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 2, 1);
        assertThat(outcome.firstAttemptClean()).isFalse();
    }

    @Test void workerTransportTimeoutIsNotClean() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2);
        StubFactory transport = new StubFactory(Set.of(), Set.of()) {
            @Override boolean timeout(int batch, int attempt) { return batch == 1; }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::kind)
                .contains(AttemptOutcome.Kind.TIMEOUT);
    }

    @Test void workerHttpErrorIsNotClean() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2);
        StubFactory transport = new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) { return batch == 1 ? 500 : 200; }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::kind)
                .contains(AttemptOutcome.Kind.HTTP_ERROR);
    }

    @Test void recoveredSecondBatch503WithFullFallbackRemainsCompleteWithoutEvidence() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2);
        StubFactory transport = new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) {
                return batch == 2 && attempt == 1 ? 503 : 200;
            }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.failureClass()).isNull();
        assertThat(outcome.failureEvidence()).isNull();
        assertThat(adapter.deliveredQuestions()).hasSize(adapter.item.requestedQuestionCount());
        assertThat(outcome.attempts()).extracting(AttemptOutcome::kind)
                .contains(AttemptOutcome.Kind.HTTP_ERROR);
        assertThat(outcome.attempts().getLast().generationId()).isEqualTo(adapter.id() + SEQUENTIAL_ONE);
    }

    /** Both Long direct and pool replace one inconsistent item: COMPLETE, no class or evidence, first
     * attempt unclean, final success, no wrapper retry, separate cretry, and no recovered fallback. */
    @Test void longDirectAndPoolConsistencyReplacementIsComplete() throws Exception {
        for (var subgroup : List.of(ClassACaseManifest.Subgroup.DIRECT,
                ClassACaseManifest.Subgroup.LONG_EXAM_POOL)) {
            AbstractClassAAdapter adapter = adapter(caseFor(subgroup, 1), 2);
            CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
                @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                    return batch == 1 && attempt == 1 && !retry ? 1 : 0;
                }
            });
            assertCompleteConsistency(adapter, outcome, false);
            assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                    .contains(adapter.id() + BATCH_ONE, adapter.id() + BATCH_TWO,
                            adapter.id() + CRETRY_ONE);
            assertThat(outcome.attempts().stream().filter(a -> a.generationId().endsWith(CRETRY_ONE)).toList())
                    .extracting(AttemptOutcome::attempt).containsExactly(1);
        }
    }

    /** Two batch retries get global cretry ordinals; the first 503 is absorbed and the second
     * recovers, so COMPLETE has no class or evidence. */
    @Test void twoBatchRetriesOneHttpAndOneRecoveryRemainComplete() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return attempt == 1 && !retry ? 1 : 0;
            }
            @Override int status(int batch, int attempt) { return batch == 1 && attempt == 2 ? 503 : 200; }
        });
        assertCompleteConsistency(adapter, outcome, false);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .contains(adapter.id() + CRETRY_ONE, adapter.id() + CRETRY_TWO);
        assertThat(outcome.attempts().stream().filter(a -> a.generationId().contains("-cretry-")).toList())
                .extracting(AttemptOutcome::kind).contains(AttemptOutcome.Kind.HTTP_ERROR, AttemptOutcome.Kind.OK);
    }

    /** A failed replacement is omitted but +2 absorbs it: COMPLETE still uses RECOVERED_PARSE on
     * the parent label, with no case class or evidence and no recovered fallback. */
    @Test void absorbedConsistencyOmissionRemainsComplete() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && attempt == 1 && !retry ? 1 : 0;
            }
            @Override int status(int batch, int attempt) { return batch == 1 && attempt == 2 ? 503 : 200; }
        });
        assertCompleteConsistency(adapter, outcome, false);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .contains(adapter.id() + CRETRY_ONE);
        assertThat(outcome.attempts().stream().filter(a -> a.generationId().equals(adapter.id() + BATCH_ONE))
                .findFirst().orElseThrow().parseSchemaFailure()).isTrue();
    }

    /** An inconsistent item precedes a blank explanation in batch attempt one; the wrapper retries
     * at attempt two and its own consistency retry is verified. COMPLETE has no class or evidence. */
    @Test void batchWrapperAttemptTwoHasItsOwnConsistencyRetry() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && !retry && (attempt == 1 || attempt == 3) ? 1 : 0;
            }
            @Override boolean blankExplanation(int batch, int attempt) { return batch == 1 && attempt == 1; }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.failureClass()).isNull();
        assertThat(outcome.failureEvidence()).isNull();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .contains(adapter.id() + BATCH_ONE, adapter.id() + CRETRY_ONE, adapter.id() + CRETRY_TWO);
        assertThat(outcome.attempts().stream().filter(a -> a.generationId().endsWith(CRETRY_ONE))
                .findFirst().orElseThrow().parseSchemaFailure()).isTrue();
        assertThat(outcome.attempts().stream().filter(a -> a.generationId().endsWith(CRETRY_TWO)).toList())
                .extracting(AttemptOutcome::attempt).containsExactly(2);
    }

    /** A recovered retry can precede a batch throw; sequential salvage still gives COMPLETE,
     * null class and evidence, and recoveredFallback=true. */
    @Test void recoveredRetryThenBatchThrowUsesSequentialFallback() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && attempt == 1 && !retry ? 1 : 0;
            }
            @Override boolean blankExplanation(int batch, int attempt) { return batch == 1 && attempt == 1; }
            @Override int status(int batch, int attempt) { return batch == 1 && attempt == 3 ? 503 : 200; }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.failureClass()).isNull();
        assertThat(outcome.failureEvidence()).isNull();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .contains(adapter.id() + CRETRY_ONE, adapter.id() + SEQUENTIAL_ONE);
        assertThat(outcome.attempts().stream().filter(a -> a.generationId().endsWith(CRETRY_ONE))
                .findFirst().orElseThrow().kind()).isEqualTo(AttemptOutcome.Kind.OK);
        assertThat(recoveredFallback(adapter, outcome)).isTrue();
    }

    /** Six inconsistent direct items with failed replacements leave 24/25: FAILED UNKNOWN with
     * CONSISTENCY_UNSEPARATED and a retry count in the evidence. */
    @Test void sixConsistencyOmissionsLeaveLongDirectShort() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 ? retry ? 1 : attempt == 1 ? 6 : 0 : 0;
            }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(UNKNOWN);
        assertThat(outcome.failureEvidence()).contains(RULE_CONSISTENCY_UNSEPARATED, "delivered=24/25",
                "retries=6");
    }

    /** A batch cretry 503 plus independently failed batch and sequential parse calls is FAILED
     * UNKNOWN CONSISTENCY_UNSEPARATED; the HTTP_ERROR:503 remains in terminal evidence. */
    @Test void mixedBatchRetryHttpAndIndependentParseUsesRuleB() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && attempt == 1 && !retry ? 1 : 0;
            }
            @Override int status(int batch, int attempt) { return batch == 1 && attempt == 2 ? 503 : 200; }
            @Override boolean blankExplanation(int batch, int attempt) { return batch != 1; }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(UNKNOWN);
        assertThat(outcome.failureEvidence()).contains(RULE_CONSISTENCY_UNSEPARATED, HTTP_503_TERMINAL,
                TERMINALS_TOKEN, RETRIES_ONE);
    }

    /** The timeout twin is FAILED UNKNOWN CONSISTENCY_UNSEPARATED with TIMEOUT:0 retained. */
    @Test void mixedBatchRetryTimeoutAndIndependentParseUsesRuleB() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && attempt == 1 && !retry ? 1 : 0;
            }
            @Override boolean timeout(int batch, int attempt) { return batch == 1 && attempt == 2; }
            @Override boolean blankExplanation(int batch, int attempt) { return batch != 1; }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(UNKNOWN);
        assertThat(outcome.failureEvidence()).contains(RULE_CONSISTENCY_UNSEPARATED, "TIMEOUT:0",
                TERMINALS_TOKEN, RETRIES_ONE);
    }

    /** An independent batch 503 preserves R1 even with a cretry 503: FAILED HTTP_ERROR with
     * both HTTP_ERROR:503 terminals in the evidence. */
    @Test void independentBatch503PreservesHttpClassBesideRetry503() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batch == 1 && attempt == 1 && !retry ? 1 : 0;
            }
            @Override int status(int batch, int attempt) {
                return batch == 1 && attempt == 2 || batch == 2 ? 503 : 200;
            }
            @Override boolean blankExplanation(int batch, int attempt) { return batch == 0; }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(outcome.failureEvidence()).contains("rule=R1", HTTP_503_TERMINAL, RETRIES_ONE);
    }

    private static void assertCompleteConsistency(AbstractClassAAdapter adapter, CaseArmOutcome outcome,
            boolean fallback) {
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.failureClass()).isNull();
        assertThat(outcome.failureEvidence()).isNull();
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
        assertThat(outcome.retried()).isFalse();
        assertThat(recoveredFallback(adapter, outcome)).isEqualTo(fallback);
    }

    private static boolean recoveredFallback(AbstractClassAAdapter adapter, CaseArmOutcome outcome) {
        List<Stage1Receipt.Signal> calls = outcome.attempts().stream()
                .map(a -> new Stage1Receipt.Signal(a.parseSchemaFailure() ? "SCHEMA_OR_PARSE" : "SUCCESS",
                        a.attempt(), 1, 200, a.generationId())).toList();
        return ResultsPipeline.recoveredFallback(new Stage1Receipt.CaseRow(adapter.id(), "LONG_EXAM", "synthetic",
                outcome.state(), outcome.firstAttemptClean(), outcome.finalSuccess(), outcome.failureClass(),
                BigDecimal.ZERO, BigDecimal.ZERO, calls, List.of(), "synthetic"));
    }

    /** Board pool recovered replacement is COMPLETE; an omitted replacement yields UNKNOWN
     * CONSISTENCY_UNSEPARATED with delivered=0/24 and retries=1. */
    @Test void boardPoolConsistencyReplacementAndOmission() throws Exception {
        for (boolean omit : List.of(false, true)) {
            AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2);
            CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
                @Override String valid(JsonNode body, int call) throws IOException {
                    String response = super.valid(body, call);
                    String name = body.path("text").path("format").path("name").asText();
                    int count = body.path("text").path("format").path("schema")
                            .path("properties").path(QUESTIONS).path("minItems").asInt();
                    if (count != 12 && !(omit && name.endsWith(CONSISTENCY_SUFFIX))) return response;
                    if (count == 12 && call != 1) return response;
                    ObjectNode envelope = (ObjectNode) json.readTree(response);
                    ObjectNode payload = (ObjectNode) json.readTree(envelope.path(OUTPUT_TEXT).asText());
                    ObjectNode question = (ObjectNode) payload.path(QUESTIONS).get(0);
                    question.putArray("choices").add("12 cm").add("15 cm").add("18 cm").add("21 cm");
                    question.put("answer", "A");
                    question.put("explanation", "The length is 15 cm.");
                    envelope.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                    return json.writeValueAsString(envelope);
                }
            });
            assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                    .contains(adapter.id() + "-cretry-1");
            if (omit) {
                assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
                assertThat(outcome.failureClass()).isEqualTo(UNKNOWN);
                assertThat(outcome.failureEvidence())
                        .contains(RULE_CONSISTENCY_UNSEPARATED, RETRIES_ONE, "delivered=0/24");
            } else {
                assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
                assertThat(outcome.failureClass()).isNull();
            }
        }
    }

    private CaseArmOutcome run(AbstractClassAAdapter adapter, StubFactory transport) throws Exception {
        StageRunner.RunInput input = new StageRunner.RunInput(MODEL, KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN),
                Map.of(adapter.cellId(), new ForecastReservation(5_000, 5_000, PRICE, PRICE, PRICE)),
                PRICE, PRICE, null, tempDir);
        return StageRunner.run(input, transport, List.of(adapter)).outcomes().getFirst();
    }

    private ClassACaseManifest.Case caseFor(ClassACaseManifest.Subgroup subgroup, int sources) {
        List<ClassACaseManifest.Source> sourceList = new ArrayList<>();
        for (int index = 0; index < sources; index++)
            sourceList.add(new ClassACaseManifest.Source("Cells " + index,
                    "Cells have membranes. Synthetic source " + index + ".",
                    "Cells contain a membrane. Synthetic source " + index + ".",
                    List.of(MEMBRANE), List.of("cells"), BIOLOGY, BIOLOGY, null,
                    LearnerLevel.COLLEGE));
        int count = switch (subgroup) {
            case DIRECT -> 25;
            case LONG_EXAM_POOL -> 48;
            case BOARD_EXAM_POOL -> 24;
        };
        return new ClassACaseManifest.Case("synthetic-" + subgroup + "-" + sources,
                ClassACaseManifest.Workflow.LONG_EXAM, "synthetic", LearnerLevel.COLLEGE,
                null, BIOLOGY, false, List.copyOf(sourceList), count, null, false, subgroup);
    }

    private AbstractClassAAdapter adapter(ClassACaseManifest.Case item, int workers) {
        return switch (item.subgroup()) {
            case DIRECT -> new LongExamDirectAdapter(item, workers);
            case LONG_EXAM_POOL -> new LongExamPoolAdapter(item, workers);
            case BOARD_EXAM_POOL -> new BoardExamPoolAdapter(item);
        };
    }

    private class StubFactory implements ClientHttpRequestFactory {
        final List<byte[]> forwarded = new CopyOnWriteArrayList<>();
        final Map<String, List<byte[]>> forwardedByBatch = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        private final Set<Integer> badFirstBatches;
        private final Set<Integer> badAllBatches;
        private final AtomicInteger sequence = new AtomicInteger();

        StubFactory(Set<Integer> badFirstBatches, Set<Integer> badAllBatches) {
            this.badFirstBatches = badFirstBatches;
            this.badAllBatches = badAllBatches;
        }

        boolean timeout(int batch, int attempt) { return false; }
        int status(int batch, int attempt) { return 200; }
        int inconsistentItems(int batch, int attempt, boolean retry) { return 0; }
        boolean blankExplanation(int batch, int attempt) { return false; }

        @Override public MockClientHttpRequest createRequest(java.net.URI uri, HttpMethod method) {
            return new MockClientHttpRequest(method, uri) {
                @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() throws IOException {
                    byte[] body = getBodyAsBytes();
                    assertThat(body).isEqualTo(ArmAssertingInterceptor.inFlightRequestBody());
                    forwarded.add(body.clone());
                    String batch = BatchTaggingExecutor.currentBatch();
                    if (batch != null) forwardedByBatch.computeIfAbsent(batch,
                            ignored -> new CopyOnWriteArrayList<>()).add(body.clone());
                    int batchNumber = batch == null ? 0 : Integer.parseInt(batch.substring(batch.lastIndexOf('-') + 1));
                    int attempt = attempts.computeIfAbsent(batch == null ? "sequential" : batch,
                            ignored -> new AtomicInteger()).incrementAndGet();
                    if (timeout(batchNumber, attempt)) throw new java.net.SocketTimeoutException("offline timeout");
                    int call = sequence.incrementAndGet();
                    String response = badAllBatches.contains(batchNumber)
                            || badFirstBatches.contains(batchNumber) && attempt == 1
                            ? broken() : valid(json.readTree(body), call);
                    return new MockClientHttpResponse(response.getBytes(StandardCharsets.UTF_8),
                            status(batchNumber, attempt));
                }
            };
        }

        private String broken() { return "{\"output_text\":\"broken\",\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}"; }

        String valid(JsonNode body, int call) throws IOException {
            int count = body.path("text").path("format").path("schema").path("properties")
                    .path(QUESTIONS).path("minItems").asInt();
            ObjectNode payload = json.createObjectNode();
            ArrayNode questions = payload.putArray(QUESTIONS);
            for (int index = 0; index < count; index++) {
                ObjectNode question = questions.addObject();
                question.put("question", "Synthetic generated question " + call + "-" + index + "?");
                question.putArray("choices").add("Correct").add("Wrong B").add("Wrong C").add("Wrong D");
                question.put("answer", "A");
                question.put("explanation", "Correct is supported by the synthetic note.");
                question.put("concept", MEMBRANE);
                question.put("keyConcept", MEMBRANE);
            }
            String batchTag = BatchTaggingExecutor.currentBatch();
            int batch = batchTag == null ? 0 : Integer.parseInt(batchTag.substring(batchTag.lastIndexOf('-') + 1));
            int attempt = attempts.get(batchTag == null ? "sequential" : batchTag).get();
            boolean retry = body.path("text").path("format").path("name").asText()
                    .endsWith(CONSISTENCY_SUFFIX);
            int bad = Math.min(count, inconsistentItems(batch, attempt, retry));
            for (int index = 0; index < bad; index++) {
                ObjectNode question = (ObjectNode) questions.get(index);
                question.putArray("choices").add("12 cm").add("15 cm").add("18 cm").add("21 cm");
                question.put("answer", "A");
                question.put("explanation", "The length is 15 cm.");
            }
            if (count > 1 && blankExplanation(batch, attempt))
                ((ObjectNode) questions.get(1)).put("explanation", "");
            ObjectNode response = json.createObjectNode();
            response.put(OUTPUT_TEXT, json.writeValueAsString(payload));
            response.putObject("usage").put(INPUT_TOKENS, 100).put(OUTPUT_TOKENS, 100);
            return json.writeValueAsString(response);
        }
    }
}
