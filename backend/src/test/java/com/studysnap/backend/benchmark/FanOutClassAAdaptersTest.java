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
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String INPUT_COUNT_MISMATCH = "INPUT_COUNT_MISMATCH";
    private static final String RULE_R1 = "rule=R1";
    private static final String RULE_R3 = "rule=R3";
    private static final String RULE_R4 = "rule=R4";
    private static final String RULE_REJECTION = "rule=REJECTION";
    private static final String RULE_COUNT = "rule=COUNT";
    private static final String ZERO_OF_TWENTY_FIVE = "delivered=0/25";
    private static final String ZERO_OF_FORTY_EIGHT = "delivered=0/48";
    private static final String ZERO_OF_TWENTY_FOUR = "delivered=0/24";
    private static final String HTTP_400_TERMINAL = "HTTP_ERROR:400";
    private static final String ERROR_ENVELOPE = "{\"error\":{\"type\":\"invalid_request_error\",\"code\":\"invalid_json_schema\",\"message\":\"synthetic\"},\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}";
    private static final String BROKEN_RESPONSE = "{\"output_text\":\"broken\",\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}";
    private static final String FIRST_BATCH_QUESTION = "Synthetic generated question 1-0?";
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

    /** Both manifest-built batch 400s fail; two broken 200 sequential attempts leave Long direct
     * FAILED HTTP_ERROR R1, with HTTP_ERROR:400 and delivered=0/25. This kills fanOut=false. */
    @Test void directBatchRejectionsRemainOperationalAfterBrokenFallback() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(0)) {
            @Override int status(int batch, int attempt) { return batch == 0 ? 200 : 400; }
            @Override String valid(JsonNode body, int call) throws IOException {
                return BatchTaggingExecutor.currentBatch() == null ? super.valid(body, call) : ERROR_ENVELOPE;
            }
        });
        assertThat(adapter.harness().batchExecutor()).isNotNull();
        assertFailure(outcome, HTTP_ERROR, RULE_R1, HTTP_400_TERMINAL, ZERO_OF_TWENTY_FIVE);
    }

    /** Release-session audit addition (AX-1b-b): Codex reported a surviving boundary (only batch ATTEMPT ONE counts
     *  as manifest-built) because every fixture used attempt-one 400s. The classifier javadoc says a batch attempt
     *  TWO qualifies: each batch's first attempt is a broken 200 and its wrapper attempt two is the enveloped 400;
     *  the broken sequential fallback leaves delivered 0: FAILED HTTP_ERROR R1, HTTP_ERROR:400, delivered=0/25. */
    @Test void directBatchAttemptTwoRejectionsAreStillManifestBuilt() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(1, 2), Set.of(0)) {
            @Override int status(int batch, int attempt) { return batch == 0 || attempt == 1 ? 200 : 400; }
            @Override String valid(JsonNode body, int call) throws IOException {
                return BatchTaggingExecutor.currentBatch() == null ? super.valid(body, call) : ERROR_ENVELOPE;
            }
        });
        assertThat(adapter.harness().batchExecutor()).isNotNull();
        assertFailure(outcome, HTTP_ERROR, RULE_R1, HTTP_400_TERMINAL, ZERO_OF_TWENTY_FIVE);
    }

    /** The same batch rejection and broken fallback in Long pool is swallowed by pool generation:
     * FAILED HTTP_ERROR R1, HTTP_ERROR:400, delivered=0/48. This also kills fanOut=false. */
    @Test void longPoolBatchRejectionsRemainOperationalAfterBrokenFallback() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(0)) {
            @Override int status(int batch, int attempt) { return batch == 0 ? 200 : 400; }
            @Override String valid(JsonNode body, int call) throws IOException {
                return BatchTaggingExecutor.currentBatch() == null ? super.valid(body, call) : ERROR_ENVELOPE;
            }
        });
        assertThat(adapter.harness().batchExecutor()).isNotNull();
        assertFailure(outcome, HTTP_ERROR, RULE_R1, HTTP_400_TERMINAL, ZERO_OF_FORTY_EIGHT);
    }

    /** A successful first batch, rejected second batch and rejected sequential salvage precede
     * two broken full-fallback 200s: FAILED UNKNOWN REJECTION. The later sequential 400 is not
     * manifest-built. This does not kill fanOut=false. */
    @Test void rejectedSequentialSalvageMakesLongDirectUnknown() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) {
                return batch == 2 || batch == 0 && attempt == 1 ? 400 : 200;
            }
            @Override String valid(JsonNode body, int call) throws IOException {
                return call == 2 || call == 3 ? ERROR_ENVELOPE
                        : call > 3 ? BROKEN_RESPONSE : super.valid(body, call);
            }
        });
        assertFailure(outcome, UNKNOWN, RULE_REJECTION, HTTP_400_TERMINAL, ZERO_OF_TWENTY_FIVE);
    }

    /** Both Long pool batches and both full fallback attempts return broken 200 bodies:
     * FAILED SCHEMA_OR_PARSE R3, delivered=0/48; the pool swallows generation failure. */
    @Test void longPoolAllParseIsSchemaFailure() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(0, 1, 2)));
        assertFailure(outcome, SCHEMA_OR_PARSE, RULE_R3, ZERO_OF_FORTY_EIGHT);
    }

    /** Batch two 503 forces salvage; its valid ten-item response repeats one first-batch question.
     * Dedup alone leaves Long direct FAILED HTTP_ERROR R1, delivered=24/25. */
    @Test void directFallbackDedupLeavesShortHttpFailure() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) { return batch == 2 ? 503 : 200; }
            @Override String valid(JsonNode body, int call) throws IOException {
                String response = super.valid(body, call);
                if (call != 3) return response;
                ObjectNode envelope = (ObjectNode) json.readTree(response);
                ObjectNode payload = (ObjectNode) json.readTree(envelope.path(OUTPUT_TEXT).asText());
                ((ObjectNode) payload.path(QUESTIONS).get(0)).put("question", FIRST_BATCH_QUESTION);
                envelope.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                return json.writeValueAsString(envelope);
            }
        });
        assertFailure(outcome, HTTP_ERROR, RULE_R1, HTTP_503_TERMINAL, "delivered=24/25");
    }

    /** In a three-source Long direct request the second source's batches and full fallback parse
     * fail; the other sources contribute 9 and 8: FAILED SCHEMA_OR_PARSE R3, delivered=17/25. */
    @Test void directSecondSourceParseFailureKeepsOtherContributors() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 3), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of(0, 3, 4)));
        assertFailure(outcome, SCHEMA_OR_PARSE, RULE_R3, "delivered=17/25");
        assertThat(adapter.harness().batchExecutor().submissions()).isEqualTo(6);
    }

    /** First Board pool 503 prevents its second production call: FAILED INPUT_COUNT_MISMATCH
     * COUNT, delivered=0/24. Flip target, pending AX-1b-c. */
    @Test void boardPoolFirstFailureHasCountMismatch() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) { return attempt == 1 ? 503 : 200; }
        });
        assertThat(adapter.harness().batchExecutor()).isNull();
        assertFailure(outcome, INPUT_COUNT_MISMATCH, RULE_COUNT, ZERO_OF_TWENTY_FOUR);
    }

    /** Second Board pool 503 follows a successful first call: FAILED HTTP_ERROR R1,
     * delivered=0/24, because the pool swallows the exception. */
    @Test void boardPoolSecondFailureIsHttpError() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override int status(int batch, int attempt) { return attempt == 2 ? 503 : 200; }
        });
        assertThat(adapter.harness().batchExecutor()).isNull();
        assertFailure(outcome, HTTP_ERROR, RULE_R1, HTTP_503_TERMINAL, ZERO_OF_TWENTY_FOUR);
    }

    /** Board pool first-call and second-call 400s remain FAILED UNKNOWN REJECTION because
     * fanOut is false and the two-call count or later index denies manifest attribution. */
    @Test void boardPoolRejectionsRemainUnknown() throws Exception {
        for (int rejectedCall : List.of(1, 2)) {
            AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 1);
            CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
                @Override int status(int batch, int attempt) { return attempt == rejectedCall ? 400 : 200; }
                @Override String valid(JsonNode body, int call) throws IOException {
                    return call == rejectedCall ? ERROR_ENVELOPE : super.valid(body, call);
                }
            });
            assertThat(adapter.harness().batchExecutor()).isNull();
            assertFailure(outcome, UNKNOWN, RULE_REJECTION, HTTP_400_TERMINAL, ZERO_OF_TWENTY_FOUR);
        }
    }

    /** The Board pool's second successful 12-item response repeats one first-call question.
     * The pool rejects 23/24 and delivers zero: FAILED SHORT_DELIVERY(0) R4 with only 200 receipts. */
    @Test void boardPoolCrossCallDuplicateIsSilentShortDelivery() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override String valid(JsonNode body, int call) throws IOException {
                String response = super.valid(body, call);
                if (call != 2) return response;
                ObjectNode envelope = (ObjectNode) json.readTree(response);
                ObjectNode payload = (ObjectNode) json.readTree(envelope.path(OUTPUT_TEXT).asText());
                ((ObjectNode) payload.path(QUESTIONS).get(0)).put("question", FIRST_BATCH_QUESTION);
                envelope.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                return json.writeValueAsString(envelope);
            }
        });
        assertFailure(outcome, SHORT_DELIVERY, RULE_R4, ZERO_OF_TWENTY_FOUR);
        assertThat(outcome.attempts()).allSatisfy(attempt ->
                assertThat(attempt.kind()).isEqualTo(AttemptOutcome.Kind.OK));
    }

    /** Six valid second-batch questions repeat first-batch texts, so merged Long direct output
     * has 24 items: FAILED SHORT_DELIVERY(24) R4 with only successful 200 receipts. */
    @Test void directBatchDedupIsSilentShortDelivery() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1);
        CaseArmOutcome outcome = run(adapter, new StubFactory(Set.of(), Set.of()) {
            @Override String valid(JsonNode body, int call) throws IOException {
                String response = super.valid(body, call);
                if (call != 2) return response;
                ObjectNode envelope = (ObjectNode) json.readTree(response);
                ObjectNode payload = (ObjectNode) json.readTree(envelope.path(OUTPUT_TEXT).asText());
                for (int index = 0; index < 6; index++)
                    ((ObjectNode) payload.path(QUESTIONS).get(index))
                            .put("question", "Synthetic generated question 1-" + index + "?");
                envelope.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                return json.writeValueAsString(envelope);
            }
        });
        assertFailure(outcome, SHORT_DELIVERY, RULE_R4, "delivered=24/25");
        assertThat(outcome.attempts()).allSatisfy(attempt ->
                assertThat(attempt.kind()).isEqualTo(AttemptOutcome.Kind.OK));
    }

    private static void assertFailure(CaseArmOutcome outcome, String failureClass, String... evidence) {
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(failureClass);
        assertThat(outcome.failureEvidence()).contains(evidence);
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

    // ---- AX-4a: reporting-only event counts carried on the in-memory outcome ----
    private static final String COUNTS_DEDUP = "deduplication:NOT_OBSERVABLE";

    /** Asserts every count (validator, provider, consistency, wrapper, omissions, shortDelivery), the
     * fixed deduplication reason, and that the counts agree with the outcome's own aligned groups. */
    private static void assertEventCounts(CaseArmOutcome outcome, Integer validator, Integer provider,
            Integer consistency, Integer wrapper, Integer omissions, Integer shortDelivery) {
        EventCounts counts = outcome.eventCounts();
        assertThat(counts).as("counts on %s", outcome).isNotNull();
        assertThat(java.util.Arrays.asList(counts.validatorRejections(), counts.providerRejections(),
                counts.consistencyRetries(), counts.wrapperRetries(), counts.omissions(),
                counts.shortDelivery(), counts.deduplication())).as("counts on %s", outcome.caseArmId())
                .containsExactly(validator, provider, consistency, wrapper, omissions, shortDelivery, null);
        assertThat(counts.unavailable()).containsExactly(COUNTS_DEDUP);
        assertThat(counts.consistencyRetries()).as("cretry groups").isEqualTo((int) outcome.attempts().stream()
                .filter(attempt -> attempt.generationId().contains("-cretry-")).count());
        assertThat(counts.wrapperRetries()).as("wrapper attempts").isEqualTo((int) outcome.attempts().stream()
                .filter(attempt -> !attempt.generationId().contains("-cretry-") && attempt.attempt() >= 2).count());
    }

    private StubFactory boardPoolConsistency(boolean omit) {
        return new StubFactory(Set.of(), Set.of()) {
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
        };
    }

    @Test void eventCountsCleanFanOutAdaptersAreObservedZeros() throws Exception {
        for (var subgroup : ClassACaseManifest.Subgroup.values())
            assertEventCounts(run(adapter(caseFor(subgroup, 1), 2), new StubFactory(Set.of(), Set.of())),
                    0, 0, 0, 0, 0, 0);
    }

    @Test void eventCountsRecoveredRetryForLongDirectAndPool() throws Exception {
        for (var subgroup : List.of(ClassACaseManifest.Subgroup.DIRECT, ClassACaseManifest.Subgroup.LONG_EXAM_POOL)) {
            CaseArmOutcome outcome = run(adapter(caseFor(subgroup, 1), 2), new StubFactory(Set.of(), Set.of()) {
                @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                    return batch == 1 && attempt == 1 && !retry ? 1 : 0;
                }
            });
            assertThat(outcome.state()).as(subgroup.name()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertEventCounts(outcome, 1, 0, 1, 0, 0, 0);
        }
    }

    /** Long pool: the rejected replacement is omitted (two rejections, one omission). */
    @Test void eventCountsLongPoolOmittedReplacement() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 && (retry || attempt == 1) ? 1 : 0;
                    }
                });
        assertEventCounts(outcome, 2, 0, 1, 0, 1, 0);
    }

    @Test void eventCountsBoardPoolRecoveredAndOmittedReplacement() throws Exception {
        CaseArmOutcome recovered = run(adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2),
                boardPoolConsistency(false));
        assertThat(recovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertEventCounts(recovered, 1, 0, 1, 0, 0, 0);
        CaseArmOutcome omitted = run(adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2),
                boardPoolConsistency(true));
        assertThat(omitted.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertEventCounts(omitted, 2, 0, 1, 0, 1, 24);
    }

    /** FanOut COMPLETE row with an absorbed omission (the replacement 503 is a reason-form omission,
     * not a second rejection): the row is COMPLETE and still records the omission. */
    @Test void eventCountsAbsorbedOmissionOnACompleteRow() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 && attempt == 1 && !retry ? 1 : 0;
                    }
                    @Override int status(int batch, int attempt) { return batch == 1 && attempt == 2 ? 503 : 200; }
                });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertEventCounts(outcome, 1, 0, 1, 0, 1, 0);
    }

    /** The wrapper's attempt two has its own consistency retry: one wrapper retry, two cretries (a
     * rule counting the attempt-2 cretry as a wrapper retry gives 2). */
    @Test void eventCountsWrapperAttemptTwoWithItsOwnConsistencyRetry() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 && !retry && (attempt == 1 || attempt == 3) ? 1 : 0;
                    }
                    @Override boolean blankExplanation(int batch, int attempt) { return batch == 1 && attempt == 1; }
                });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertEventCounts(outcome, 2, 0, 2, 1, 0, 0);
    }

    @Test void eventCountsSixOmissionsLeaveLongDirectShortByOne() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 ? retry ? 1 : attempt == 1 ? 6 : 0 : 0;
                    }
                });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertEventCounts(outcome, 12, 0, 6, 0, 6, 1);
    }

    /** Two workers log on their own threads into the same per-call appender: every worker event is
     * counted exactly once (a wrapper retry in batch one, a replacement in batch two). */
    @Test void eventCountsParallelWorkerEventsAreCountedOnce() throws Exception {
        for (int round = 0; round < 3; round++) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2),
                    new StubFactory(Set.of(1), Set.of()) {
                        @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                            return batch == 2 && attempt == 1 && !retry ? 1 : 0;
                        }
                    });
            assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertEventCounts(outcome, 1, 0, 1, 1, 0, 0);
        }
    }

    @Test void eventCountsBoardPoolProviderRejection() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int status(int batch, int attempt) { return attempt == 1 ? 400 : 200; }
                    @Override String valid(JsonNode body, int call) throws IOException {
                        return call == 1 ? ERROR_ENVELOPE : super.valid(body, call);
                    }
                });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertEventCounts(outcome, 0, 1, 0, 0, 0, 24);
    }

    /** AX-4a fix round: the adapter's NO_RECEIPTS branch (AbstractClassAAdapter, the branch that
     * returns {@code today} with {@code classification.sourceEvidence()}). The classifier gives
     * NO_RECEIPTS only for zero receipts AND no throw (ClassAFailureClassifier, receipts.isEmpty()),
     * so a workflow that THROWS before any call is UNKNOWN rule=ZERO on the other branch; this branch
     * needs a workflow that RETURNS with no provider call. Production path: a second pool dispatch
     * reaches a pool it already generated, and ExamQuestionPoolService.generatePoolAsync returns at
     * its READY guard before any call. The READY pool carries the fields production writes at READY
     * that the guard and the adapter read (status, questions, size; served keys reset); learnerLevel
     * and refreshedAt are not set because nothing here reads them. A missing pack is NOT used: the pool's
     * study_pack_id has ON DELETE CASCADE (V58), so "pool present, pack gone" is unreachable.
     * Wrong rule (counts dropped on this branch): eventCounts null on a FAILED row. */
    @Test void eventCountsNoReceiptsReadyPoolRedispatchIsObservedZeros() throws Exception {
        for (var subgroup : List.of(ClassACaseManifest.Subgroup.LONG_EXAM_POOL,
                ClassACaseManifest.Subgroup.BOARD_EXAM_POOL)) {
            ClassACaseManifest.Case item = caseFor(subgroup, 1);
            String mode = subgroup == ClassACaseManifest.Subgroup.LONG_EXAM_POOL
                    ? com.studysnap.backend.service.ExamQuestionPoolService.MODE_LONG_EXAM
                    : com.studysnap.backend.service.ExamQuestionPoolService.MODE_BOARD_EXAM;
            List<String> statuses = new ArrayList<>();
            AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
                @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                    if (subgroup == ClassACaseManifest.Subgroup.LONG_EXAM_POOL) harness.installBatchExecutor(2);
                    java.util.UUID poolId = harness.preparePool(mode);
                    var pool = harness.mocked(ExamQuestionPoolRepository.class).findByIdForUpdate(poolId)
                            .orElseThrow();
                    List<com.studysnap.backend.dto.QuizItem> generated = new ArrayList<>();
                    for (int index = 0; index < item.requestedQuestionCount(); index++)
                        generated.add(new com.studysnap.backend.dto.QuizItem(
                                "Previously generated question " + index + "?",
                                List.of("Correct", "Wrong B", "Wrong C", "Wrong D"), 0, MEMBRANE,
                                "Correct is supported by the synthetic note."));
                    pool.setQuestions(List.copyOf(generated));
                    pool.setPoolSize(generated.size());
                    pool.setGenerationStatus("READY");
                    pool.setServedQuestionKeys(List.of());
                    harness.service(com.studysnap.backend.service.ExamQuestionPoolService.class)
                            .generatePoolAsync(poolId);
                    statuses.add(pool.getGenerationStatus());
                    return harness.persistedPoolQuestions(poolId);
                }
            };
            StubFactory transport = new StubFactory(Set.of(), Set.of());
            CaseArmOutcome outcome = run(adapter, transport);
            assertThat(statuses).as(subgroup.name()).containsExactly("READY");
            assertThat(transport.forwarded).as(subgroup.name()).isEmpty();
            assertThat(adapter.signals()).as(subgroup.name()).isEmpty();
            assertThat(outcome.attempts()).as(subgroup.name()).isEmpty();
            assertThat(adapter.deliveredQuestions()).as(subgroup.name()).hasSize(item.requestedQuestionCount());
            assertFailure(outcome, INPUT_COUNT_MISMATCH, "thrown=none", "terminals=none", "rule=ZERO",
                    "delivered=" + item.requestedQuestionCount() + "/" + item.requestedQuestionCount());
            assertThat(outcome.failureEvidence()).as(subgroup.name()).doesNotContain("retries=");
            assertEventCounts(outcome, 0, 0, 0, 0, 0, 0);
        }
    }

    // ---- AX-4b: the counts persisted in the Stage 1 row ----
    private static final String COUNTS_RECEIPT = "receipt.json";
    private static final String COUNTS_CRETRY = "-cretry-";

    private StubFactory inconsistentWhere(java.util.function.IntPredicate batches, boolean retryBad,
            java.util.function.IntPredicate attempts) {
        return new StubFactory(Set.of(), Set.of()) {
            @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                return batches.test(batch) && (retry ? retryBad : attempts.test(attempt)) ? 1 : 0;
            }
        };
    }

    /** Runs one fan-out case, persists its Stage 1 receipt through the strict write and read, and checks
     * the persisted counts against the outcome's and against the row's own persisted groups. */
    private Stage1Receipt.CaseRow persisted(AbstractClassAAdapter adapter, StubFactory transport, String name,
            int validator, int provider, int consistency, int wrapper, int omissions, int shortDelivery)
            throws Exception {
        Path directory = tempDir.resolve(name);
        StageRunner.RunInput input = new StageRunner.RunInput(MODEL, KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN),
                Map.of(adapter.cellId(), new ForecastReservation(5_000, 5_000, PRICE, PRICE, PRICE)),
                PRICE, PRICE, null, directory);
        StageRunner.RunSummary run = StageRunner.run(input, transport, List.of(adapter));
        CaseArmOutcome outcome = run.outcomes().getFirst();
        assertEventCounts(outcome, validator, provider, consistency, wrapper, omissions, shortDelivery);
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "freeze", "head"), "LUNA",
                MODEL, StageCapLedger.Stage.STAGE_1, java.time.Instant.EPOCH, "case-set",
                Map.of(adapter.id(), "row-" + name), Map.of(adapter.id(), adapter.item.workflow().name()), run);
        receipt.write(directory.resolve(COUNTS_RECEIPT));
        Stage1Receipt.CaseRow row = Stage1Receipt.read(directory.resolve(COUNTS_RECEIPT)).cases().getFirst();
        assertThat(row).as(name).isEqualTo(receipt.cases().getFirst());
        assertThat(row.state()).as(name).isEqualTo(outcome.state());
        assertThat(row.eventCounts()).as(name).isNotNull().isEqualTo(outcome.eventCounts());
        assertThat(row.eventCounts().consistencyRetries()).as(name).isEqualTo((int) row.llmCalls().stream()
                .filter(call -> call.groupId().contains(COUNTS_CRETRY)).count());
        assertThat(row.eventCounts().wrapperRetries()).as(name).isEqualTo((int) row.llmCalls().stream()
                .filter(call -> !call.groupId().contains(COUNTS_CRETRY) && call.attempt() >= 2).count());
        return row;
    }

    /** Stage 1 column for Long direct, Long pool and Board pool: recovered (COMPLETE), omitted (FAILED or
     * absorbed on a COMPLETE row), the wrapper attempt with its own cretry, and two parallel workers. */
    @Test void eventCountsPersistInTheStage1RowForTheFanOutAdapters() throws Exception {
        for (var subgroup : List.of(ClassACaseManifest.Subgroup.DIRECT, ClassACaseManifest.Subgroup.LONG_EXAM_POOL)) {
            Stage1Receipt.CaseRow recovered = persisted(adapter(caseFor(subgroup, 1), 2),
                    inconsistentWhere(batch -> batch == 1, false, attempt -> attempt == 1),
                    "recovered-" + subgroup, 1, 0, 1, 0, 0, 0);
            assertThat(recovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        }
        Stage1Receipt.CaseRow poolOmitted = persisted(adapter(caseFor(ClassACaseManifest.Subgroup.LONG_EXAM_POOL, 1), 1),
                inconsistentWhere(batch -> batch == 1, true, attempt -> attempt == 1), "pool-omitted", 2, 0, 1, 0, 1, 0);
        assertThat(poolOmitted.state()).isNotEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        Stage1Receipt.CaseRow boardRecovered = persisted(adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2),
                boardPoolConsistency(false), "board-recovered", 1, 0, 1, 0, 0, 0);
        assertThat(boardRecovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        Stage1Receipt.CaseRow boardOmitted = persisted(adapter(caseFor(ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, 1), 2),
                boardPoolConsistency(true), "board-omitted", 2, 0, 1, 0, 1, 24);
        assertThat(boardOmitted.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        Stage1Receipt.CaseRow absorbed = persisted(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 && attempt == 1 && !retry ? 1 : 0;
                    }
                    @Override int status(int batch, int attempt) { return batch == 1 && attempt == 2 ? 503 : 200; }
                }, "absorbed", 1, 0, 1, 0, 1, 0);
        assertThat(absorbed.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        Stage1Receipt.CaseRow six = persisted(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 ? retry ? 1 : attempt == 1 ? 6 : 0 : 0;
                    }
                }, "six-omissions", 12, 0, 6, 0, 6, 1);
        assertThat(six.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        persisted(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 1),
                new StubFactory(Set.of(), Set.of()) {
                    @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                        return batch == 1 && !retry && (attempt == 1 || attempt == 3) ? 1 : 0;
                    }
                    @Override boolean blankExplanation(int batch, int attempt) { return batch == 1 && attempt == 1; }
                }, "wrapper-and-cretry", 2, 0, 2, 1, 0, 0);
        for (int round = 0; round < 3; round++)
            persisted(adapter(caseFor(ClassACaseManifest.Subgroup.DIRECT, 1), 2),
                    new StubFactory(Set.of(1), Set.of()) {
                        @Override int inconsistentItems(int batch, int attempt, boolean retry) {
                            return batch == 2 && attempt == 1 && !retry ? 1 : 0;
                        }
                    }, "two-workers-" + round, 1, 0, 1, 1, 0, 0);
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
