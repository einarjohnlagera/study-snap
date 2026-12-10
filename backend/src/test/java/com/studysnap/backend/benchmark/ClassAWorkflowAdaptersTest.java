package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.repository.GeneratedQuizRepository;
import com.studysnap.backend.repository.UserRepository;
import com.studysnap.backend.service.StudyPackGenerationContextResolver;
import com.studysnap.backend.util.LlmResponseUtils;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.slf4j.LoggerFactory;
import com.studysnap.backend.service.impl.OpenAiLlmStudyPackService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** Offline public-entry guards for preregistration sections 3, 7 and Addendum 2. */
class ClassAWorkflowAdaptersTest {
    private static final String MODEL = "gpt-6-luna";
    private static final String KEY = "offline-fake-key";
    private static final String INTERACTIVE_ROUTE = "INTERACTIVE_QUIZ";
    private static final String ADAPTIVE_OPERATION = "note_lib_adaptive_quiz";
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String SUCCESS = "SUCCESS";
    private static final String COMMENTARY = "plain commentary";
    private static final String OUTPUT_TEXT = "output_text";
    private static final String INPUT_TOKENS = "input_tokens";
    private static final String OUTPUT_TOKENS = "output_tokens";
    private static final String QUESTIONS = "questions";
    private static final String MEMBRANE = "Membrane";
    private static final String BIOLOGY = "Biology";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String DUPLICATE_DELIVERY = "DUPLICATE_DELIVERY";
    private static final String INPUT_COUNT_MISMATCH = "INPUT_COUNT_MISMATCH";
    private static final String TIMEOUT = "TIMEOUT";
    private static final String CONSISTENCY_SUFFIX = "_consistency_retry";
    private static final String RETRY_ONE = "-cretry-1";
    private static final String RETRY_TWO = "-cretry-2";
    private static final String RULE_CONSISTENCY = "rule=CONSISTENCY";
    private static final String RULE_R1 = "rule=R1";
    private static final String RULE_R3 = "rule=R3";
    private static final String RULE_REJECTION = "rule=REJECTION";
    private static final String RULE_ZERO = "rule=ZERO";
    private static final String THROWN_NONE = "thrown=none";
    private static final String TERMINAL_HTTP_400 = "terminals=HTTP_ERROR:400";
    private static final String TERMINAL_PARSE_200 = "terminals=SCHEMA_OR_PARSE:200";
    private static final String TERMINALS_NONE = "terminals=none";
    private static final String CODE_UNAVAILABLE = "code=LLM_UNAVAILABLE";
    private static final String CODE_INVALID_OUTPUT = "code=LLM_INVALID_OUTPUT";
    private static final String ZERO_OF_FIVE = "delivered=0/5";
    private static final String ZERO_OF_TWELVE = "delivered=0/12";
    private static final String ZERO_OF_TWENTY_FOUR = "delivered=0/24";
    private static final String TWENTY_OF_THIRTY = "delivered=20/30";
    private static final String RULE_COUNT = "rule=COUNT";
    private static final String RULE_R2 = "rule=R2";
    private static final String RULE_THROWN = "rule=THROWN";
    private static final String RETRIES_ONE = "retries=1";
    private static final String CODE_REQUEST_FAILED = "code=LLM_REQUEST_FAILED";
    private static final String THROWN_WIRING = "thrown=SyntheticWiringFailure";
    private static final String TRANSPORT_ASSERTION = "synthetic transport assertion";
    private static final String ERROR_ENVELOPE = "{\"error\":{\"type\":\"invalid_request_error\",\"code\":\"invalid_json_schema\",\"message\":\"synthetic\"},\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}";
    private static final String TRANSIENT_ERROR_ENVELOPE = "{\"error\":{\"type\":\"server_error\",\"code\":\"backend_unavailable\",\"message\":\"synthetic\"},\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}";
    private static final String RATE_LIMIT_ERROR_ENVELOPE = "{\"error\":{\"type\":\"rate_limit_error\",\"code\":\"rate_limit_exceeded\",\"message\":\"synthetic\"},\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}";
    private static final String BLANK_BODY = "";
    private static final String MALFORMED_LOG = "action=llm_call malformed";
    private static final BigDecimal PRICE = BigDecimal.ONE;
    private final ObjectMapper json = new ObjectMapper();
    @TempDir Path tempDir;

    @Test void allArmSlotsUseTheCandidateIncludingCritique() {
        var settings = ArmRouting.forModel(MODEL, KEY).getSettings();
        assertThat(List.of(settings.getModelFree(), settings.getModelPremium(),
                settings.getModelInteractiveQuiz(), settings.getModelPaidInteractive(),
                settings.getModelCritique())).containsExactly(MODEL, MODEL, MODEL, MODEL, MODEL);
    }

    @Test void noteAdaptiveUsesProductionOperationAndRoute() throws Exception {
        assertWorkflow(ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                ADAPTIVE_OPERATION, INTERACTIVE_ROUTE);
    }

    @Test void planAdaptiveUsesProductionOperationAndRoute() throws Exception {
        assertWorkflow(ClassACaseManifest.Workflow.PLAN_ADAPTIVE,
                ADAPTIVE_OPERATION, INTERACTIVE_ROUTE);
    }

    @Test void teacherUsesProductionOperationAndRoute() throws Exception {
        assertWorkflow(ClassACaseManifest.Workflow.TEACHER_QUIZ,
                "note_lib_teacher_quiz", INTERACTIVE_ROUTE);
    }

    @Test void teacherPublicOverrideChangesTheProductionRequest() throws Exception {
        ClassACaseManifest.Case base = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        ClassACaseManifest.Case override = new ClassACaseManifest.Case(base.caseId(), base.workflow(),
                base.stratum(), LearnerLevel.BOARD_EXAM_REVIEW, base.domainContext(), base.subject(),
                base.quantitative(), base.sources(), base.requestedQuestionCount(), base.difficulty(), base.reserve());
        StubFactory baseTransport = new StubFactory(false);
        StubFactory overrideTransport = new StubFactory(false);
        assertThat(run(adapter(base), baseTransport).state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(run(adapter(override), overrideTransport).state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(overrideTransport.forwarded.getFirst()).isNotEqualTo(baseTransport.forwarded.getFirst());
    }

    @Test void boardExamUsesProductionOperationAndRoute() throws Exception {
        assertWorkflow(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT,
                "note_lib_board_exam", INTERACTIVE_ROUTE);
    }

    @Test void interviewUsesProductionOperationAndRoute() throws Exception {
        assertWorkflow(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE,
                "note_lib_interview_practice", "PAID_INTERACTIVE");
    }

    private void assertWorkflow(ClassACaseManifest.Workflow workflow, String operation, String route) throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(workflow, 1));
        StubFactory transport = new StubFactory(false);
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(adapter.signals()).hasSize(1);
        assertThat(adapter.signals().getFirst().operation()).isEqualTo(operation);
        assertThat(adapter.signals().getFirst().route()).isEqualTo(route);
        assertThat(adapter.signals().getFirst().model()).isEqualTo(MODEL);
        assertThat(transport.forwarded).hasSize(1);
        assertThat(adapter.requestBodyDigests()).containsExactly(
                ArmAssertingInterceptor.digest(transport.forwarded.getFirst()));
        JsonNode body = json.readTree(transport.forwarded.getFirst());
        assertThat(body.path("model").asText()).isEqualTo(MODEL);
        assertThat(body.has("max_output_tokens")).isFalse();
        assertThat(body.has("temperature")).isFalse();
        assertThat(body.has("reasoning")).isFalse();
        assertThat(adapter.deliveredQuestions()).isNotEmpty();
        assertThat(adapter.deliveredContent()).isSameAs(adapter.deliveredQuestions());
        // Blind key review needs the answer key of every delivered question; a redacted DTO would hide it.
        assertThat(adapter.deliveredQuestions()).allSatisfy(question ->
                assertThat(question.getCorrectIndex() != null || question.getCorrectIndices() != null)
                        .as("delivered question carries its answer key").isTrue());
        ClassAServiceHarness harness = adapter.harness();
        StudyPackGenerationContextResolver resolver = harness.mocked(StudyPackGenerationContextResolver.class);
        verify(harness.mocked(UserRepository.class), atLeastOnce()).findById(harness.userId);
        if (workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ) {
            verify(resolver, atLeastOnce()).resolve(harness.userId, harness.note(0));
            verify(harness.mocked(GeneratedQuizRepository.class)).save(any());
        } else {
            verify(resolver, atLeastOnce()).resolveForStudyPack(eq(harness.userId), any());
            assertThat(harness.savedSessions()).hasSize(1);
            var saved = harness.savedSessions().getFirst();
            if (workflow == ClassACaseManifest.Workflow.NOTE_ADAPTIVE) {
                assertThat(saved.getStudyPackId()).isEqualTo(harness.pack(0).getId());
                assertThat(saved.getSourceCollectionId()).isNull();
            } else if (workflow == ClassACaseManifest.Workflow.PLAN_ADAPTIVE) {
                assertThat(saved.getStudyPackId()).isNull();
                assertThat(saved.getSourceCollectionId()).isNotNull();
            } else if (workflow == ClassACaseManifest.Workflow.INTERVIEW_PRACTICE) {
                assertThat(saved.getSessionState()).containsEntry("subMode", "INTERVIEW");
            } else {
                assertThat(saved.getSessionState()).containsEntry("mode", "board_exam");
            }
        }
    }

    @Test void sequentialSourcesAreDistinctCallsNotRetries() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 2));
        StubFactory transport = new StubFactory(false);
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(transport.forwarded).hasSize(2);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::attempt)
                .containsExactly(1, 1);
        assertThat(outcome.retried()).isFalse();
        assertThat(outcome.firstAttemptClean()).isTrue();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 1);
    }

    @Test void planAdaptiveTwoSourcesMakeTwoProductionCalls() throws Exception {
        assertTwoSourceCalls(ClassACaseManifest.Workflow.PLAN_ADAPTIVE);
    }

    @Test void productionDerivedCountMustMatchManifestReceipt() throws Exception {
        ClassACaseManifest.Case base = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        ClassACaseManifest.Case wrong = new ClassACaseManifest.Case(base.caseId(), base.workflow(),
                base.stratum(), base.noteLevel(), base.domainContext(), base.subject(),
                base.quantitative(), base.sources(), 7, base.difficulty(), base.reserve());
        CaseArmOutcome outcome = run(adapter(wrong), new StubFactory(false));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(INPUT_COUNT_MISMATCH);
    }

    @Test void boardExamTwoSourcesMakeTwoProductionCalls() throws Exception {
        assertTwoSourceCalls(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT);
    }

    private void assertTwoSourceCalls(ClassACaseManifest.Workflow workflow) throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(workflow, 2));
        StubFactory transport = new StubFactory(false);
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(transport.forwarded).hasSize(2);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::attempt)
                .containsExactly(1, 1);
        assertThat(outcome.retried()).isFalse();
        assertThat(outcome.firstAttemptClean()).isTrue();
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 1);
    }

    @Test void recoveredParseFailureRemainsFirstAttemptFailure() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        StubFactory transport = new StubFactory(true);
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::outcome)
                .containsExactly(SCHEMA_OR_PARSE, SUCCESS);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
        assertThat(outcome.retried()).isTrue();
    }

    @Test void productionHttpErrorSignalMapsToAttemptKind() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        StubFactory transport = new StubFactory(false) {
            @Override int status() { return 500; }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::outcome)
                .containsExactly(HTTP_ERROR);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::kind)
                .containsExactly(AttemptOutcome.Kind.HTTP_ERROR);
        assertThat(outcome.finalSuccess()).isFalse();
    }

    @Test void productionTimeoutSignalMapsToAttemptKind() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        StubFactory transport = new StubFactory(false) {
            @Override boolean timeout() { return true; }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::outcome)
                .containsExactly(TIMEOUT);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::kind)
                .containsExactly(AttemptOutcome.Kind.TIMEOUT);
        assertThat(outcome.finalSuccess()).isFalse();
    }

    @Test void lunaTwoItemShapeFeedsCommentaryToRealExtractorThenRetries() throws Exception {
        StubFactory validProducer = new StubFactory(false);
        ObjectNode request = json.createObjectNode();
        request.putObject("text").putObject("format").putObject("schema").putObject("properties")
                .putObject(QUESTIONS).put("minItems", 10);
        String validFinalAnswer = json.readTree(validProducer.valid(request)).path(OUTPUT_TEXT).asText();
        ObjectNode envelope = twoItemEnvelope(COMMENTARY, validFinalAnswer);
        assertThat(LlmResponseUtils.findOutputJson(envelope)).contains(COMMENTARY);
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        StubFactory transport = new StubFactory(true) {
            @Override String first(JsonNode body) throws IOException {
                String finalAnswer = json.readTree(valid(body)).path(OUTPUT_TEXT).asText();
                return json.writeValueAsString(twoItemEnvelope(COMMENTARY, finalAnswer));
            }
        };
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(adapter.signals()).extracting(ProductionCallSignals.Signal::outcome)
                .containsExactly(SCHEMA_OR_PARSE, SUCCESS);
        assertThat(outcome.firstAttemptClean()).isFalse();
        assertThat(outcome.finalSuccess()).isTrue();
    }

    /** Expected classes: 503/429 and enveloped 400/422 are HTTP_ERROR; bare 400/422
     * are UNKNOWN; socket timeout is TIMEOUT; status-zero connect failure is HTTP_ERROR;
     * invalid output is SCHEMA_OR_PARSE; duplicate Teacher output is UNKNOWN while
     * swallowed Note duplicates are SHORT_DELIVERY(0); a pre-call throw is UNKNOWN.
     * A blank 2xx response stops the ledger but keeps Teacher UNKNOWN or Note
     * SCHEMA_OR_PARSE. Teacher propagates LLM exceptions; Note Adaptive swallows them.
     * Every classifier-called failure carries content-free evidence in the outcome. */
    @Test void teacherAndNote503AreOperationalWithDifferentThrownEvidence() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override int status() { return 503; }
                @Override String valid(JsonNode body) { return TRANSIENT_ERROR_ENVELOPE; }
            });
            assertFailure(outcome, HTTP_ERROR, "terminals=HTTP_ERROR:503", RULE_R1,
                    workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ
                            ? "thrown=AppException;code=LLM_REQUEST_FAILED" : THROWN_NONE);
        }
    }

    @Test void teacher429IsOperational() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) {
                    @Override int status() { return 429; }
                    @Override String valid(JsonNode body) { return RATE_LIMIT_ERROR_ENVELOPE; }
                });
        assertFailure(outcome, HTTP_ERROR, "terminals=HTTP_ERROR:429", RULE_R1);
    }

    @Test void enveloped400IsOperationalForTeacherAndNote() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            AbstractClassAAdapter adapter = adapter(caseFor(workflow, 1));
            CaseArmOutcome outcome = run(adapter, new StubFactory(false) {
                @Override int status() { return 400; }
                @Override String valid(JsonNode body) { return ERROR_ENVELOPE; }
            });
            assertThat(adapter.signals()).as("aligned signals for " + workflow).hasSize(1);
            assertFailure(outcome, HTTP_ERROR, TERMINAL_HTTP_400, RULE_R1);
        }
    }

    @Test void bare400And422RemainUnknownButEnveloped422IsOperational() throws Exception {
        for (int status : List.of(400, 422)) {
            CaseArmOutcome bare = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                    new StubFactory(false) {
                        @Override int status() { return status; }
                        @Override String valid(JsonNode body) { return "<html>synthetic rejection</html>"; }
                    });
            assertFailure(bare, UNKNOWN, "terminals=HTTP_ERROR:" + status, RULE_REJECTION);
        }
        CaseArmOutcome empty = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) {
                    @Override int status() { return 400; }
                    @Override String valid(JsonNode body) { return BLANK_BODY; }
                });
        assertFailure(empty, UNKNOWN, TERMINAL_HTTP_400, RULE_REJECTION);
        CaseArmOutcome enveloped = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) {
                    @Override int status() { return 422; }
                    @Override String valid(JsonNode body) { return ERROR_ENVELOPE; }
                });
        assertFailure(enveloped, HTTP_ERROR, "terminals=HTTP_ERROR:422", RULE_R1);
    }

    @Test void teacherSocketTimeoutAndConnectFailureHaveDistinctClasses() throws Exception {
        CaseArmOutcome timeout = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) { @Override boolean timeout() { return true; } });
        assertFailure(timeout, TIMEOUT, CODE_UNAVAILABLE, "terminals=TIMEOUT:0", "rule=R2");
        CaseArmOutcome connect = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) {
                    @Override public MockClientHttpRequest createRequest(java.net.URI uri, HttpMethod method) {
                        return new MockClientHttpRequest(method, uri) {
                            @Override protected org.springframework.http.client.ClientHttpResponse executeInternal()
                                    throws IOException {
                                throw new java.net.ConnectException("offline connection refused");
                            }
                        };
                    }
                });
        assertFailure(connect, HTTP_ERROR, CODE_UNAVAILABLE, "terminals=HTTP_ERROR:0", RULE_R1);
    }

    @Test void emptyOutputAndTruncatedTextAreParseFailures() throws Exception {
        for (String response : List.of(
                "{\"output\":[],\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}",
                "{\"output_text\":\"{\\\"questions\\\":[\",\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}")) {
            CaseArmOutcome teacher = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                    new StubFactory(false) { @Override String valid(JsonNode body) { return response; } });
            assertFailure(teacher, SCHEMA_OR_PARSE, CODE_INVALID_OUTPUT,
                    TERMINAL_PARSE_200, RULE_R3);
            CaseArmOutcome note = run(adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1)),
                    new StubFactory(false) { @Override String valid(JsonNode body) { return response; } });
            assertFailure(note, SCHEMA_OR_PARSE, THROWN_NONE, RULE_R3);
        }
    }

    @Test void duplicatesAreUnknownForTeacherAndShortForNote() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override String valid(JsonNode body) throws IOException {
                    JsonNode response = json.readTree(super.valid(body));
                    ObjectNode payload = (ObjectNode) json.readTree(response.path(OUTPUT_TEXT).asText());
                    ArrayNode questions = (ArrayNode) payload.path(QUESTIONS);
                    for (int index = 1; index < questions.size(); index++) questions.set(index, questions.get(0).deepCopy());
                    ((ObjectNode) response).put(OUTPUT_TEXT, json.writeValueAsString(payload));
                    return json.writeValueAsString(response);
                }
            });
            if (workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ)
                assertFailure(outcome, UNKNOWN, "thrown=GeneratedQuizGenerationFailedException", "rule=THROWN");
            else {
                assertFailure(outcome, SHORT_DELIVERY, THROWN_NONE, "rule=R4", ZERO_OF_FIVE);
                assertThat(outcome.deliveredQuestionCount()).isZero();
            }
        }
        // Production handles duplicate Teacher output before returning; this injected
        // delivery checks the shared adapter's separate duplicate flag with SUCCESS signals.
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        AbstractClassAAdapter injected = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                List<com.studysnap.backend.dto.QuizItem> questions =
                        new ArrayList<>(new TeacherQuizAdapter(item).invoke(harness));
                questions.set(1, questions.getFirst());
                return questions;
            }
        };
        CaseArmOutcome direct = run(injected, new StubFactory(false));
        assertFailure(direct, DUPLICATE_DELIVERY, THROWN_NONE, "terminals=SUCCESS:200", "rule=R4");
    }

    @Test void modelReturningOneFewerQuestionIsParseFailure() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override String valid(JsonNode body) throws IOException {
                    JsonNode response = json.readTree(super.valid(body));
                    ObjectNode payload = (ObjectNode) json.readTree(response.path(OUTPUT_TEXT).asText());
                    ArrayNode questions = (ArrayNode) payload.path(QUESTIONS);
                    questions.remove(questions.size() - 1);
                    ((ObjectNode) response).put(OUTPUT_TEXT, json.writeValueAsString(payload));
                    return json.writeValueAsString(response);
                }
            });
            assertFailure(outcome, SCHEMA_OR_PARSE, TERMINAL_PARSE_200, RULE_R3);
        }
    }

    @Test void commentaryOnBothAttemptsIsParseFailure() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false) {
                    @Override String valid(JsonNode body) throws IOException {
                        String answer = json.readTree(super.valid(body)).path(OUTPUT_TEXT).asText();
                        return json.writeValueAsString(twoItemEnvelope(COMMENTARY, answer));
                    }
                });
        assertFailure(outcome, SCHEMA_OR_PARSE, CODE_INVALID_OUTPUT,
                TERMINAL_PARSE_200, RULE_R3);
        assertThat(outcome.attempts()).hasSize(2);
    }

    @Test void deliveredCountMismatchStaysInputMismatchAndEnvelopedRejectionWithMismatchIsUnknown()
            throws Exception {
        ClassACaseManifest.Case base = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        ClassACaseManifest.Case wrong = new ClassACaseManifest.Case(base.caseId(), base.workflow(),
                base.stratum(), base.noteLevel(), base.domainContext(), base.subject(),
                base.quantitative(), base.sources(), 7, base.difficulty(), base.reserve());
        CaseArmOutcome delivered = run(adapter(wrong), new StubFactory(false));
        assertFailure(delivered, INPUT_COUNT_MISMATCH, "rule=COUNT", "delivered=5/7");
        CaseArmOutcome rejected = run(adapter(wrong), new StubFactory(false) {
            @Override int status() { return 400; }
            @Override String valid(JsonNode body) { return ERROR_ENVELOPE; }
        });
        assertFailure(rejected, UNKNOWN, TERMINAL_HTTP_400, RULE_REJECTION);
    }

    @Test void preCallWiringThrowIsUnknownWithZeroReceiptEvidence() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            ClassACaseManifest.Case item = caseFor(workflow, 1);
            AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, workflow) {
                @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                    throw new SyntheticWiringFailure();
                }
            };
            CaseArmOutcome outcome = run(adapter, new StubFactory(false));
            assertFailure(outcome, UNKNOWN, THROWN_WIRING, TERMINALS_NONE, RULE_ZERO);
        }
    }

    @Test void realNoteAdapterPrepareFailureBeforeHttpUsesZeroReceiptRule() throws Exception {
        ClassACaseManifest.Case base = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        List<String> keyConcepts = new java.util.AbstractList<>() {
            private int reads;
            @Override public String get(int index) {
                if (index != 0) throw new IndexOutOfBoundsException(index);
                if (++reads > 1) throw new SyntheticWiringFailure();
                return MEMBRANE;
            }
            @Override public int size() { return 1; }
        };
        ClassACaseManifest.Source original = base.sources().getFirst();
        ClassACaseManifest.Source injected = new ClassACaseManifest.Source(original.title(),
                original.noteText(), original.summary(), keyConcepts, original.tags(),
                original.courseProgram(), original.subject(), original.domainContext(), original.noteLevel());
        ClassACaseManifest.Case item = new ClassACaseManifest.Case(base.caseId(), base.workflow(),
                base.stratum(), base.noteLevel(), base.domainContext(), base.subject(),
                base.quantitative(), List.of(injected), base.requestedQuestionCount(),
                base.difficulty(), base.reserve());
        AbstractClassAAdapter adapter = adapter(item);
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertFailure(outcome, UNKNOWN, THROWN_WIRING, TERMINALS_NONE, RULE_ZERO);
    }

    @Test void noReceiptWithoutThrowKeepsShortClassAndCarriesZeroRuleEvidence() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                return List.of();
            }
            @Override protected boolean requestCountsMatch(
                    List<ArmAssertingInterceptor.CallReceipt> receipts, StageRunner.CallResult result) {
                return true;
            }
        };
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertFailure(outcome, SHORT_DELIVERY, THROWN_NONE, TERMINALS_NONE,
                RULE_ZERO, ZERO_OF_FIVE);
        assertThat(outcome.deliveredQuestionCount()).isZero();
    }

    @Test void malformedLogIsHarnessUnknown() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(MALFORMED_LOG);
                return List.of();
            }
        };
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertFailure(outcome, UNKNOWN, "thrown=IllegalArgumentException;rule=HARNESS");
    }

    @Test void blankBodyStopsLedgerButKeepsAdapterClass() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override String valid(JsonNode body) { return BLANK_BODY; }
            });
            assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
            assertThat(outcome.failureClass()).isEqualTo(workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ
                    ? UNKNOWN : SCHEMA_OR_PARSE);
            assertThat(outcome.failureEvidence()).contains("rule=");
        }
    }

    @Test void transportAssertionErrorStillEscapesRuntimeWrap() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        StubFactory transport = new StubFactory(false) {
            @Override public MockClientHttpRequest createRequest(java.net.URI uri, HttpMethod method) {
                return new MockClientHttpRequest(method, uri) {
                    @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() {
                        throw new AssertionError(TRANSPORT_ASSERTION);
                    }
                };
            }
        };
        assertThatThrownBy(() -> run(adapter, transport)).isInstanceOf(AssertionError.class)
                .hasMessageContaining(TRANSPORT_ASSERTION);
        // Production keeps a thread-local pending call log after Error. Flush it in this test
        // so the next fixture does not inherit a phantom SUCCESS signal.
        run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)), new StubFactory(false));
    }

    @Test void lateMalformedLogDoesNotReplaceNonQuiescentClass() throws Exception {
        CountDownLatch hold = new CountDownLatch(1);
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                harness.installBatchExecutor(1);
                harness.batchExecutor().execute(() -> {
                    LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(MALFORMED_LOG);
                    try { hold.await(); }
                    catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
                });
                return List.of();
            }
            @Override protected Duration quiescenceBound() { return Duration.ofMillis(100); }
        };
        try {
            CaseArmOutcome outcome = run(adapter, new StubFactory(false));
            assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
            assertThat(outcome.failureClass()).isEqualTo("INCONCLUSIVE_NON_QUIESCENT_BATCH");
            assertThat(outcome.failureEvidence()).isNull();
        } finally {
            hold.countDown();
        }
    }

    @Test void signalMismatchRemainsInconclusiveWithoutEvidence() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                        "action=llm_call operation=note_lib_adaptive_quiz route=INTERACTIVE_QUIZ "
                                + "model=gpt-6-luna attempt=1 outcome=SUCCESS");
                return List.of();
            }
        };
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        assertThat(outcome.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        assertThat(outcome.failureEvidence()).isNull();
    }

    @Test void legacyResultAndOutcomeFormsKeepNullEvidence() {
        List<StageRunner.CallResult> results = List.of(
                new StageRunner.CallResult(false, Set.of(), UNKNOWN),
                new StageRunner.CallResult(false, Set.of(), UNKNOWN,
                        List.of(), Set.of(), List.of(), List.of()),
                new StageRunner.CallResult(false, Set.of(), UNKNOWN,
                        List.of(), Set.of(), List.of(), List.of(), 0));
        List<CaseArmOutcome> outcomes = List.of(
                new CaseArmOutcome("legacy-nine", List.of(), false, false, false, UNKNOWN,
                        CaseArmOutcome.State.FAILED, BigDecimal.ZERO, BigDecimal.ZERO),
                new CaseArmOutcome("legacy-ten", List.of(), false, false, false, UNKNOWN,
                        CaseArmOutcome.State.FAILED, BigDecimal.ZERO, BigDecimal.ZERO, 0));
        assertThat(results).allSatisfy(result -> assertThat(result.failureEvidence()).isNull());
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.failureEvidence()).isNull());
    }

    private static final class SyntheticWiringFailure extends RuntimeException {}

    private static void assertFailure(CaseArmOutcome outcome, String failureClass, String... evidence) {
        assertThat(outcome.failureClass()).isEqualTo(failureClass);
        assertThat(outcome.failureEvidence()).as("outcome %s", outcome).isNotNull().contains(evidence);
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
    }

    private ObjectNode twoItemEnvelope(String commentary, String finalAnswer) {
        ObjectNode response = json.createObjectNode();
        ArrayNode output = response.putArray("output");
        output.addObject().put("type", "message").put("channel", "commentary")
                .putArray("content").addObject().put("type", OUTPUT_TEXT).put("text", commentary);
        output.addObject().put("type", "message").put("channel", "final_answer")
                .putArray("content").addObject().put("type", OUTPUT_TEXT).put("text", finalAnswer);
        response.putObject("usage").put(INPUT_TOKENS, 100).put(OUTPUT_TOKENS, 100);
        return response;
    }

    private CaseArmOutcome run(AbstractClassAAdapter adapter, StubFactory transport) throws Exception {
        StageRunner.RunInput input = new StageRunner.RunInput(MODEL, KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN),
                Map.of(adapter.cellId(), new ForecastReservation(1_000, 1_000, PRICE, PRICE, PRICE)),
                PRICE, PRICE, null, tempDir);
        return StageRunner.run(input, transport, List.of(adapter)).outcomes().getFirst();
    }

    private ClassACaseManifest.Case caseFor(ClassACaseManifest.Workflow workflow, int sources) {
        List<ClassACaseManifest.Source> sourceList = new ArrayList<>();
        for (int index = 0; index < sources; index++) {
            sourceList.add(new ClassACaseManifest.Source("Cells " + index,
                    "Cells have membranes. Synthetic source " + index + ".",
                    "Cells contain a membrane. Synthetic source " + index + ".",
                    List.of(MEMBRANE), List.of("cells"), BIOLOGY, BIOLOGY, null,
                    LearnerLevel.COLLEGE));
        }
        int count = workflow == ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT ? 12 * sources
                : workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ ? 10 : 5;
        return new ClassACaseManifest.Case("synthetic-" + workflow + "-" + sources,
                workflow, "synthetic", LearnerLevel.COLLEGE, null, BIOLOGY, false,
                List.copyOf(sourceList), count,
                workflow == ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT ? "mixed" : null, false);
    }

    private AbstractClassAAdapter adapter(ClassACaseManifest.Case item) {
        return (AbstractClassAAdapter) ClassAAdapters.from(item);
    }

    private class StubFactory implements ClientHttpRequestFactory {
        final List<byte[]> forwarded = new ArrayList<>();
        private final boolean badFirst;
        StubFactory(boolean badFirst) { this.badFirst = badFirst; }
        int status() { return 200; }
        int status(JsonNode request) { return status(); }
        boolean timeout() { return false; }
        boolean timeout(int callOrdinal) { return timeout(); }
        @Override public MockClientHttpRequest createRequest(java.net.URI uri, HttpMethod method) {
            return new MockClientHttpRequest(method, uri) {
                @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() throws IOException {
                    if (timeout(forwarded.size() + 1)) throw new java.net.SocketTimeoutException("offline timeout");
                    byte[] body = getBodyAsBytes();
                    assertThat(java.util.Arrays.equals(body,
                            ArmAssertingInterceptor.inFlightRequestBody())).isTrue();
                    forwarded.add(body.clone());
                    JsonNode request = json.readTree(body);
                    String response = badFirst && forwarded.size() == 1 ? first(request) : valid(request);
                    return new MockClientHttpResponse(response.getBytes(StandardCharsets.UTF_8), status(request));
                }
            };
        }
        String first(JsonNode body) throws IOException { return "{\"output_text\":\"broken\",\"usage\":{\"input_tokens\":100,\"output_tokens\":100}}"; }
        String valid(JsonNode body) throws IOException {
            int count = body.path("text").path("format").path("schema").path("properties")
                    .path(QUESTIONS).path("minItems").asInt(5);
            ObjectNode payload = json.createObjectNode();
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
            ObjectNode response = json.createObjectNode();
            response.put(OUTPUT_TEXT, json.writeValueAsString(payload));
            response.putObject("usage").put(INPUT_TOKENS, 100).put(OUTPUT_TOKENS, 100);
            return json.writeValueAsString(response);
        }
    }

    private class ConsistencyStubFactory extends StubFactory {
        private final int inconsistentMainItems;
        private final boolean inconsistentRetry;
        private final int retryStatus;
        private final int firstRetryStatus;
        private final boolean retryTimeout;
        private final boolean laterValidationFailure;

        ConsistencyStubFactory(int inconsistentMainItems, boolean inconsistentRetry,
                int retryStatus, int firstRetryStatus, boolean retryTimeout, boolean badFirst) {
            this(inconsistentMainItems, inconsistentRetry, retryStatus, firstRetryStatus,
                    retryTimeout, badFirst, false);
        }

        ConsistencyStubFactory(int inconsistentMainItems, boolean inconsistentRetry,
                int retryStatus, int firstRetryStatus, boolean retryTimeout, boolean badFirst,
                boolean laterValidationFailure) {
            super(badFirst);
            this.inconsistentMainItems = inconsistentMainItems;
            this.inconsistentRetry = inconsistentRetry;
            this.retryStatus = retryStatus;
            this.firstRetryStatus = firstRetryStatus;
            this.retryTimeout = retryTimeout;
            this.laterValidationFailure = laterValidationFailure;
        }

        private boolean retry(JsonNode request) {
            return request.path("text").path("format").path("name")
                    .asText().endsWith(CONSISTENCY_SUFFIX);
        }

        @Override int status(JsonNode request) {
            if (!retry(request)) return 200;
            return firstRetryStatus != 200 && forwarded.size() == 2 ? firstRetryStatus : retryStatus;
        }

        @Override boolean timeout(int callOrdinal) { return retryTimeout && callOrdinal == 2; }

        @Override String valid(JsonNode request) throws IOException {
            if (retry(request) && status(request) >= 400) return ERROR_ENVELOPE;
            ObjectNode response = (ObjectNode) json.readTree(super.valid(request));
            ObjectNode payload = (ObjectNode) json.readTree(response.path(OUTPUT_TEXT).asText());
            ArrayNode questions = (ArrayNode) payload.path(QUESTIONS);
            int bad = retry(request) ? inconsistentRetry ? 1 : 0
                    : laterValidationFailure && forwarded.size() > 2 ? 0 : inconsistentMainItems;
            for (int index = 0; index < bad; index++) {
                ObjectNode question = (ObjectNode) questions.get(index);
                question.putArray("choices").add("12 cm").add("15 cm").add("18 cm").add("21 cm");
                question.put("answer", "A");
                question.put("explanation", "The length is 15 cm.");
            }
            if (laterValidationFailure && !retry(request) && forwarded.size() == 1)
                ((ObjectNode) questions.get(1)).put("answer", "Z");
            response.put(OUTPUT_TEXT, json.writeValueAsString(payload));
            return json.writeValueAsString(response);
        }
    }

    private ConsistencyStubFactory consistency(int badMain, boolean badRetry) {
        return new ConsistencyStubFactory(badMain, badRetry, 200, 200, false, false);
    }

    private ClassACaseManifest.Case boardThirty() {
        ClassACaseManifest.Case base = caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 3);
        return new ClassACaseManifest.Case(base.caseId(), base.workflow(), base.stratum(),
                base.noteLevel(), base.domainContext(), base.subject(), base.quantitative(),
                base.sources(), 30, base.difficulty(), base.reserve());
    }

    private StubFactory statusAt(int ordinal, int status, String envelope) {
        return new StubFactory(false) {
            @Override int status() { return forwarded.size() == ordinal ? status : 200; }
            @Override String valid(JsonNode body) throws IOException {
                return forwarded.size() == ordinal ? envelope : super.valid(body);
            }
        };
    }

    /** Plan single-source 503 and manifest-built 400: FAILED HTTP_ERROR R1,
     * thrown=none, delivered=0/5. */
    @Test void planSingleSourceHttpFailuresAreR1() throws Exception {
        for (int status : List.of(503, 400)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 1)),
                    statusAt(1, status, status == 400 ? ERROR_ENVELOPE : TRANSIENT_ERROR_ENVELOPE));
            assertFailure(outcome, HTTP_ERROR, THROWN_NONE, "terminals=HTTP_ERROR:" + status,
                    RULE_R1, ZERO_OF_FIVE);
        }
    }

    /** Plan first-source 503: FAILED INPUT_COUNT_MISMATCH COUNT, delivered=0/5.
     * Flip target, pending AX-1b-c. */
    @Test void planFirstSource503AbortsWithCountMismatch() throws Exception {
        StubFactory transport = statusAt(1, 503, TRANSIENT_ERROR_ENVELOPE);
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 2)), transport);
        assertThat(transport.forwarded).hasSize(1);
        assertFailure(outcome, INPUT_COUNT_MISMATCH, THROWN_NONE, RULE_COUNT, ZERO_OF_FIVE);
    }

    /** Plan second-source 503: FAILED HTTP_ERROR R1; second-source enveloped 400:
     * FAILED UNKNOWN REJECTION, delivered=0/5 in both cases. */
    @Test void planSecondSourceStatusUsesItsReceipt() throws Exception {
        for (int status : List.of(503, 400)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 2)),
                    statusAt(2, status, status == 400 ? ERROR_ENVELOPE : TRANSIENT_ERROR_ENVELOPE));
            assertFailure(outcome, status == 400 ? UNKNOWN : HTTP_ERROR,
                    status == 400 ? RULE_REJECTION : RULE_R1, ZERO_OF_FIVE);
        }
    }

    /** Interview single-source 503 and manifest-built 400: FAILED HTTP_ERROR R1,
     * thrown LLM_REQUEST_FAILED, delivered=0/5. */
    @Test void interviewSingleSourceHttpFailuresAreR1() throws Exception {
        for (int status : List.of(503, 400)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 1)),
                    statusAt(1, status, status == 400 ? ERROR_ENVELOPE : TRANSIENT_ERROR_ENVELOPE));
            assertFailure(outcome, HTTP_ERROR, CODE_REQUEST_FAILED, RULE_R1, ZERO_OF_FIVE);
        }
    }

    /** Interview first-source timeout: FAILED INPUT_COUNT_MISMATCH COUNT,
     * thrown LLM_UNAVAILABLE, delivered=0/5. Flip target, pending AX-1b-c. */
    @Test void interviewFirstSourceTimeoutAbortsWithCountMismatch() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 2)),
                new StubFactory(false) { @Override boolean timeout() { return true; } });
        assertFailure(outcome, INPUT_COUNT_MISMATCH, CODE_UNAVAILABLE, RULE_COUNT, ZERO_OF_FIVE);
    }

    /** Interview first-source enveloped 400: FAILED UNKNOWN REJECTION despite the count
     * mismatch; second-source 400: FAILED UNKNOWN REJECTION, delivered=0/5. */
    @Test void interviewSourceRejectionsRemainUnknown() throws Exception {
        for (int ordinal : List.of(1, 2)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 2)),
                    statusAt(ordinal, 400, ERROR_ENVELOPE));
            assertFailure(outcome, UNKNOWN, CODE_REQUEST_FAILED, RULE_REJECTION, ZERO_OF_FIVE);
        }
    }

    /** Board direct single-source 503 and manifest-built 400: FAILED HTTP_ERROR R1,
     * thrown=none, delivered=0/12. */
    @Test void boardSingleSourceHttpFailuresAreR1() throws Exception {
        for (int status : List.of(503, 400)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 1)),
                    statusAt(1, status, status == 400 ? ERROR_ENVELOPE : TRANSIENT_ERROR_ENVELOPE));
            assertFailure(outcome, HTTP_ERROR, THROWN_NONE, RULE_R1, ZERO_OF_TWELVE);
        }
    }

    /** Board direct first-source 400 with two sources: FAILED HTTP_ERROR R1, delivered=0/24
     * because the contributor floor discards source two. Three sources: FAILED UNKNOWN
     * REJECTION, delivered=20/30. A later-source 400 is also UNKNOWN REJECTION. */
    @Test void boardRejectionRequiresFirstReceiptAndZeroDelivery() throws Exception {
        CaseArmOutcome two = run(adapter(caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 2)),
                statusAt(1, 400, ERROR_ENVELOPE));
        assertFailure(two, HTTP_ERROR, RULE_R1, ZERO_OF_TWENTY_FOUR);
        for (int ordinal : List.of(1, 2)) {
            CaseArmOutcome three = run(adapter(boardThirty()), statusAt(ordinal, 400, ERROR_ENVELOPE));
            assertFailure(three, UNKNOWN, RULE_REJECTION, TWENTY_OF_THIRTY);
        }
    }

    /** Board direct three-source first-source parse failure on both attempts: FAILED
     * SCHEMA_OR_PARSE R3, delivered=20/30; two-source floor gives delivered=0/24. */
    @Test void boardFirstSourceParseFailureKeepsPartialCount() throws Exception {
        for (ClassACaseManifest.Case item : List.of(boardThirty(),
                caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 2))) {
            CaseArmOutcome outcome = run(adapter(item), new StubFactory(false) {
                @Override String valid(JsonNode body) throws IOException {
                    return forwarded.size() <= 2 ? first(body) : super.valid(body);
                }
            });
            assertFailure(outcome, SCHEMA_OR_PARSE, RULE_R3,
                    item.sources().size() == 3 ? TWENTY_OF_THIRTY : ZERO_OF_TWENTY_FOUR);
        }
    }

    /** Board direct three-source first-source timeout: FAILED TIMEOUT R2,
     * delivered=20/30; two-source floor gives delivered=0/24. */
    @Test void boardFirstSourceTimeoutKeepsPartialCount() throws Exception {
        for (ClassACaseManifest.Case item : List.of(boardThirty(),
                caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 2))) {
            AtomicInteger calls = new AtomicInteger();
            CaseArmOutcome outcome = run(adapter(item), new StubFactory(false) {
                @Override boolean timeout(int ignoredOrdinal) { return calls.incrementAndGet() == 1; }
            });
            assertFailure(outcome, TIMEOUT, RULE_R2,
                    item.sources().size() == 3 ? TWENTY_OF_THIRTY : ZERO_OF_TWENTY_FOUR);
        }
    }

    /** Plan collection deduplicates a repeated second-source question without throwing:
     * FAILED SHORT_DELIVERY R4, thrown=none, delivered=4/5. */
    @Test void planCollectionDedupSilentlyShortensDelivery() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 2)),
                new StubFactory(false) {
                    @Override String valid(JsonNode body) throws IOException {
                        ObjectNode response = (ObjectNode) json.readTree(super.valid(body));
                        if (forwarded.size() == 2) {
                            ObjectNode payload = (ObjectNode) json.readTree(response.path(OUTPUT_TEXT).asText());
                            ((ObjectNode) payload.path(QUESTIONS).get(0))
                                    .put("question", "Synthetic generated question 1-0?");
                            response.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                        }
                        return json.writeValueAsString(response);
                    }
                });
        assertFailure(outcome, SHORT_DELIVERY, THROWN_NONE, "rule=R4", "delivered=4/5");
    }

    /** Plan recovered replacement: COMPLETE; retry 503: FAILED HTTP_ERROR R1,
     * retries=1, delivered=4/5. */
    @Test void planConsistencyRecoveryAndRetry503() throws Exception {
        CaseArmOutcome recovered = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 1)),
                consistency(1, false));
        assertThat(recovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        CaseArmOutcome failed = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 1)),
                new ConsistencyStubFactory(1, false, 503, 200, false, false));
        assertFailure(failed, HTTP_ERROR, RULE_R1, RETRIES_ONE, "delivered=4/5");
    }

    /** Interview recovered replacement: COMPLETE; retry 503: FAILED UNKNOWN THROWN,
     * retries=1, delivered=0/5 because omission throws INVALID_INTERVIEW_PRACTICE_REQUEST.
     * Teacher gives R1 for the same fixture; owner-visibility item O2. */
    @Test void interviewConsistencyRecoveryAndRetry503() throws Exception {
        CaseArmOutcome recovered = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 1)),
                consistency(1, false));
        assertThat(recovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        CaseArmOutcome failed = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 1)),
                new ConsistencyStubFactory(1, false, 503, 200, false, false));
        assertFailure(failed, UNKNOWN, "code=INVALID_INTERVIEW_PRACTICE_REQUEST", RULE_THROWN,
                RETRIES_ONE, ZERO_OF_FIVE);
    }

    /** Board direct recovered replacement: COMPLETE; retry 503: FAILED HTTP_ERROR R1,
     * retries=1, delivered=11/12; the sequential chain does not invoke Rule B. */
    @Test void boardConsistencyRecoveryAndRetry503() throws Exception {
        CaseArmOutcome recovered = run(adapter(caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 1)),
                consistency(1, false));
        assertThat(recovered.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        CaseArmOutcome failed = run(adapter(caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 1)),
                new ConsistencyStubFactory(1, false, 503, 200, false, false));
        assertFailure(failed, HTTP_ERROR, RULE_R1, RETRIES_ONE, "delivered=11/12");
    }

    /** Recovered Teacher and Note replacement: COMPLETE; firstAttemptClean=false, retried=false,
     * finalSuccess=true, null class and evidence. */
    @Test void recoveredConsistencyReplacementKeepsCompleteAndDistinctGroup() throws Exception {
        for (var workflow : List.of(ClassACaseManifest.Workflow.TEACHER_QUIZ,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            AbstractClassAAdapter adapter = adapter(caseFor(workflow, 1));
            CaseArmOutcome outcome = run(adapter, consistency(1, false));
            assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertThat(outcome.firstAttemptClean()).isFalse();
            assertThat(outcome.retried()).isFalse();
            assertThat(outcome.finalSuccess()).isTrue();
            assertThat(outcome.failureClass()).isNull();
            assertThat(outcome.failureEvidence()).isNull();
            assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                    .containsExactly(adapter.id() + "-seq-1", adapter.id() + RETRY_ONE);
        }
    }

    /** Two recovered Teacher/Note replacements: COMPLETE, two cretry groups, no seq-counter advance. */
    @Test void twoConsistencyReplacementsStaySeparateAndComplete() throws Exception {
        for (var workflow : List.of(ClassACaseManifest.Workflow.TEACHER_QUIZ,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            AbstractClassAAdapter adapter = adapter(caseFor(workflow, 1));
            CaseArmOutcome outcome = run(adapter, consistency(2, false));
            assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                    .containsExactly(adapter.id() + "-seq-1", adapter.id() + RETRY_ONE, adapter.id() + RETRY_TWO);
            assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 1, 1);
        }
    }

    /** Omitted Teacher/Note/Plan replacement: FAILED SCHEMA_OR_PARSE CONSISTENCY, retries=1,
     * delivered=9/10 or 4/5 in evidence; CaseArmOutcome count remains null. */
    @Test void omittedReplacementIsBoundedConsistencyFailure() throws Exception {
        for (var workflow : List.of(ClassACaseManifest.Workflow.TEACHER_QUIZ,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            AbstractClassAAdapter adapter = adapter(caseFor(workflow, 1));
            CaseArmOutcome outcome = run(adapter, consistency(1, true));
            assertFailure(outcome, SCHEMA_OR_PARSE, RULE_CONSISTENCY, "retries=1",
                    workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ ? "delivered=9/10" : "delivered=4/5");
            assertThat(outcome.deliveredQuestionCount()).isNull();
        }
    }

    /** Release-session audit change (advisor): PLAN_ADAPTIVE is NOT separable. Its collection path dedups silently
     *  per source (`QuickReviewAdaptivePracticeService` about 505 to 525, no throw), so a recovered retry plus one
     *  silent dedup loss would look like a consistency omission (shortfall 1 <= k). It stays UNKNOWN. */
    @Test void planAdaptiveOmissionIsUnseparatedBecauseItsCollectionPathDedupsSilently() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 1)),
                consistency(1, true));
        assertFailure(outcome, "UNKNOWN", "rule=CONSISTENCY_UNSEPARATED", "retries=1", "delivered=4/5");
    }

    /** Retry 503 is FAILED HTTP_ERROR R1 with retries=1; a later retry can still be verified. */
    @Test void operationalRetryKeepsHttpClassAndLaterRetryRecognition() throws Exception {
        AbstractClassAAdapter one = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome failed = run(one, new ConsistencyStubFactory(1, false, 503, 200, false, false));
        assertFailure(failed, HTTP_ERROR, RULE_R1, "retries=1");
        AbstractClassAAdapter two = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome recovered = run(two, new ConsistencyStubFactory(2, false, 200, 503, false, false));
        assertFailure(recovered, HTTP_ERROR, RULE_R1, "retries=2");
        assertThat(recovered.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(two.id() + "-seq-1", two.id() + RETRY_ONE, two.id() + RETRY_TWO);
    }

    /** Retry timeout is FAILED TIMEOUT with retries=1. */
    @Test void timedOutReplacementKeepsTimeoutClass() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new ConsistencyStubFactory(1, false, 200, 200, true, false));
        assertFailure(outcome, TIMEOUT, "retries=1");
    }

    /** Retry 400/422 is FAILED UNKNOWN REJECTION with retries=1. */
    @Test void replacementRejectionsAreNeverManifestBuilt() throws Exception {
        for (int status : List.of(400, 422)) {
            CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                    new ConsistencyStubFactory(1, false, status, 200, false, false));
            assertFailure(outcome, UNKNOWN, RULE_REJECTION, "retries=1");
        }
    }

    /** Wrapper attempt two replacement aligns without INCONCLUSIVE and keeps a cretry group. */
    @Test void wrapperAttemptTwoConsistencyReplacementAligns() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome outcome = run(adapter,
                new ConsistencyStubFactory(1, false, 200, 200, false, true));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + "-seq-1", adapter.id() + "-seq-1", adapter.id() + RETRY_ONE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 2, 2);
    }

    /** Wrapper attempt two omission is FAILED SCHEMA_OR_PARSE CONSISTENCY with retries=1
     * and delivered=9/10; its replacement keeps logged attempt 2 in a cretry group. */
    @Test void wrapperAttemptTwoOmissionKeepsConsistencyFailure() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome outcome = run(adapter,
                new ConsistencyStubFactory(1, true, 200, 200, false, true));
        assertFailure(outcome, SCHEMA_OR_PARSE, RULE_CONSISTENCY, "retries=1", "delivered=9/10");
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + "-seq-1", adapter.id() + "-seq-1", adapter.id() + RETRY_ONE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 2, 2);
    }

    /** Form 1 replacement followed by later validation failure then wrapper attempt 2:
     * COMPLETE, no seq counter advance and no parent-attempt advance from the replacement. */
    @Test void earlierReplacementDoesNotAdvanceLaterWrapperAttempt() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome outcome = run(adapter,
                new ConsistencyStubFactory(1, false, 200, 200, false, false, true));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + "-seq-1", adapter.id() + RETRY_ONE, adapter.id() + "-seq-1");
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 1, 2);
    }

    /** A replacement in source one does not consume the seq number of source two. */
    @Test void replacementDoesNotAdvanceNextSequentialSourceNumber() throws Exception {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.PLAN_ADAPTIVE, 2));
        CaseArmOutcome outcome = run(adapter, new ConsistencyStubFactory(1, false, 200, 200, false, false) {
            @Override String valid(JsonNode request) throws IOException {
                String response = super.valid(request);
                if (forwarded.size() <= 2 || request.path("text").path("format")
                        .path("name").asText().endsWith(CONSISTENCY_SUFFIX)) return response;
                ObjectNode envelope = (ObjectNode) json.readTree(response);
                ObjectNode payload = (ObjectNode) json.readTree(envelope.path(OUTPUT_TEXT).asText());
                ObjectNode question = (ObjectNode) payload.path(QUESTIONS).get(0);
                question.putArray("choices").add("Correct").add("Wrong B").add("Wrong C").add("Wrong D");
                question.put("explanation", "Correct is supported by the synthetic note.");
                envelope.put(OUTPUT_TEXT, json.writeValueAsString(payload));
                return json.writeValueAsString(envelope);
            }
        });
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(outcome.attempts()).extracting(AttemptOutcome::generationId)
                .containsExactly(adapter.id() + "-seq-1", adapter.id() + RETRY_ONE, adapter.id() + "-seq-2");
    }

    /** Interview omission throws INVALID_INTERVIEW_PRACTICE_REQUEST, hence FAILED UNKNOWN THROWN. */
    @Test void interviewOmissionRemainsThrownUnknown() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 1)),
                consistency(1, true));
        assertFailure(outcome, UNKNOWN, "rule=THROWN", "retries=1");
    }

    /** Board direct tolerates 11 of 12, so an omitted replacement is FAILED UNKNOWN
     * CONSISTENCY_UNSEPARATED with its actual delivered count in evidence. */
    @Test void boardDirectOmissionIsUnseparated() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, 1)),
                consistency(1, true));
        assertFailure(outcome, UNKNOWN, "rule=CONSISTENCY_UNSEPARATED", "retries=1", "delivered=11/12");
    }

    /** An unrelated second attempt-one parent is a real extra request and still mismatches. */
    @Test void unsuffixedExtraAttemptOneStillFailsCountRule() {
        AbstractClassAAdapter adapter = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        String id = adapter.id();
        var call = new MeteringInterceptor.Call(id + "-worker-1", adapter.cellId(), 1, 1, 200,
                null, 0, List.of(), 0, true, 0, 0, 0,
                BigDecimal.ZERO, BigDecimal.ZERO, null, false);
        var receipt = new ArmAssertingInterceptor.CallReceipt(call, 10, "digest");
        var result = new StageRunner.CallResult(false, Set.of(), null,
                List.of(id + "-seq-1", id + "-seq-2"), Set.of(),
                List.of(AttemptOutcome.Kind.OK, AttemptOutcome.Kind.OK), List.of(1, 1));
        assertThat(adapter.requestCountsMatch(List.of(receipt, receipt), result)).isFalse();
    }

    // ---- AX-4a: reporting-only event counts carried on the in-memory outcome ----
    private static final String COUNTS_DEDUP = "deduplication:NOT_OBSERVABLE";
    private static final String COUNTS_THREW = "shortDelivery:WORKFLOW_THREW";
    private static final String COUNTS_ARM_B_MODEL = "gpt-6.1-sol";
    private static final List<ClassACaseManifest.Workflow> COUNTS_SEQUENTIAL = List.of(
            ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
            ClassACaseManifest.Workflow.PLAN_ADAPTIVE, ClassACaseManifest.Workflow.INTERVIEW_PRACTICE,
            ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT);

    /** Asserts every count (validator, provider, consistency, wrapper, omissions, shortDelivery), the
     * fixed deduplication reason, and that the counts agree with the outcome's own aligned groups. */
    private static void assertEventCounts(CaseArmOutcome outcome, Integer validator, Integer provider,
            Integer consistency, Integer wrapper, Integer omissions, Integer shortDelivery, String... reasons) {
        EventCounts counts = outcome.eventCounts();
        assertThat(counts).as("counts on %s", outcome).isNotNull();
        assertThat(java.util.Arrays.asList(counts.validatorRejections(), counts.providerRejections(),
                counts.consistencyRetries(), counts.wrapperRetries(), counts.omissions(),
                counts.shortDelivery(), counts.deduplication())).as("counts on %s", outcome.caseArmId())
                .containsExactly(validator, provider, consistency, wrapper, omissions, shortDelivery, null);
        List<String> expected = new ArrayList<>(List.of(reasons));
        expected.add(COUNTS_DEDUP);
        assertThat(counts.unavailable()).containsExactlyElementsOf(expected.stream().sorted().toList());
        if (counts.consistencyRetries() != null) {
            assertThat(counts.consistencyRetries()).as("cretry groups").isEqualTo((int) outcome.attempts().stream()
                    .filter(attempt -> attempt.generationId().contains("-cretry-")).count());
            assertThat(counts.wrapperRetries()).as("wrapper attempts").isEqualTo((int) outcome.attempts().stream()
                    .filter(attempt -> !attempt.generationId().contains("-cretry-") && attempt.attempt() >= 2)
                    .count());
        }
    }

    private StageRunner.RunSummary runCases(List<StageRunner.CaseCall> cases, StubFactory transport,
            String model, Path output) throws Exception {
        Map<String, ForecastReservation> forecasts = new java.util.LinkedHashMap<>();
        for (StageRunner.CaseCall item : cases)
            forecasts.put(item.cellId(), new ForecastReservation(1_000, 1_000, PRICE, PRICE, PRICE));
        StageRunner.RunInput input = new StageRunner.RunInput(model, KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN), forecasts, PRICE, PRICE, null, output);
        return StageRunner.run(input, transport, cases);
    }

    private static StageRunner.CaseCall strippedOfCounts(AbstractClassAAdapter adapter) {
        return new StageRunner.CaseCall() {
            @Override public String id() { return adapter.id(); }
            @Override public String cellId() { return adapter.cellId(); }
            @Override public String generationId() { return adapter.generationId(); }
            @Override public StageRunner.CallResult execute(org.springframework.web.client.RestClient client,
                    com.studysnap.backend.config.StudySnapProperties properties, ArmAssertingInterceptor path) {
                return adapter.execute(client, properties, path).withEventCounts(null);
            }
            @Override public Object deliveredContent() { return adapter.deliveredContent(); }
        };
    }

    private StubFactory inconsistentFirstCallOnly() {
        return new StubFactory(false) {
            @Override String valid(JsonNode body) throws IOException {
                String response = super.valid(body);
                if (forwarded.size() != 1) return response;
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

    @Test void eventCountsCleanAndParseRetriedCasesAreObservedZerosExceptTheWrapperRetry() throws Exception {
        assertEventCounts(run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new StubFactory(false)), 0, 0, 0, 0, 0, 0);
        CaseArmOutcome parse = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)), new StubFactory(true));
        assertThat(parse.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertEventCounts(parse, 0, 0, 0, 1, 0, 0);
    }

    /** Every sequential class-A adapter reaches the consistency path; a recovered replacement is one
     * validator rejection and one consistency retry on a COMPLETE row. */
    @Test void eventCountsRecoveredRetryForEverySequentialAdapter() throws Exception {
        for (ClassACaseManifest.Workflow workflow : COUNTS_SEQUENTIAL) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), consistency(1, false));
            assertThat(outcome.state()).as(workflow.name()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertEventCounts(outcome, 1, 0, 1, 0, 0, 0);
        }
    }

    /** An omitted replacement is TWO validator rejections (the retrying line and the rejected
     * replacement's questionHash line) and one omission; a "retrying lines only" rule gives 1.
     * Interview throws on the omission, so its short delivery is unavailable, never 0 or 5. */
    @Test void eventCountsOmissionForEverySequentialAdapter() throws Exception {
        for (ClassACaseManifest.Workflow workflow : COUNTS_SEQUENTIAL) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), consistency(1, true));
            assertThat(outcome.state()).as(workflow.name()).isEqualTo(CaseArmOutcome.State.FAILED);
            if (workflow == ClassACaseManifest.Workflow.INTERVIEW_PRACTICE)
                assertEventCounts(outcome, 2, 0, 1, 0, 1, null, COUNTS_THREW);
            else assertEventCounts(outcome, 2, 0, 1, 0, 1, 1);
        }
    }

    /** A failed replacement call is a reason-form omission, not a second rejection; a 400/422
     * replacement is also a provider rejection. */
    @Test void eventCountsReplacementTransportFailuresAreReasonFormOmissions() throws Exception {
        CaseArmOutcome failed = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new ConsistencyStubFactory(1, false, 503, 200, false, false));
        assertEventCounts(failed, 1, 0, 1, 0, 1, 1);
        for (int status : List.of(400, 422)) {
            CaseArmOutcome rejected = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                    new ConsistencyStubFactory(1, false, status, 200, false, false));
            assertEventCounts(rejected, 1, 1, 1, 0, 1, 1);
        }
        CaseArmOutcome timeout = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new ConsistencyStubFactory(1, false, 200, 200, true, false));
        assertEventCounts(timeout, 1, 0, 1, 0, 1, 1);
    }

    /** A manifest 400: Teacher propagates (short delivery unavailable), Note swallows (5 of 5 short). */
    @Test void eventCountsProviderRejectionWithThrownAndSwallowedWorkflows() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome outcome = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override int status() { return 400; }
                @Override String valid(JsonNode body) { return ERROR_ENVELOPE; }
            });
            if (workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ)
                assertEventCounts(outcome, 0, 1, 0, 0, 0, null, COUNTS_THREW);
            else assertEventCounts(outcome, 0, 1, 0, 0, 0, 5);
        }
    }

    /** A cretry inherits its parent's logged attempt 2 and is not a wrapper retry (wrong rule: 2). */
    @Test void eventCountsWrapperAttemptTwoReplacementIsOneOfEach() throws Exception {
        CaseArmOutcome outcome = run(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new ConsistencyStubFactory(1, false, 200, 200, false, true));
        assertThat(outcome.attempts()).extracting(AttemptOutcome::attempt).containsExactly(1, 2, 2);
        assertEventCounts(outcome, 1, 0, 1, 1, 0, 0);
    }

    @Test void eventCountsThrownWorkflowHasNoShortDelivery() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                throw new SyntheticWiringFailure();
            }
        };
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertEventCounts(outcome, 0, 0, 0, 0, 0, null, COUNTS_THREW);
    }

    /** AX-4a fix round, complement to FanOutClassAAdaptersTest's NO_RECEIPTS test: a production
     * throw before any provider call (the teacher asks for a note that is no longer theirs, and
     * GeneratedQuizService throws NoteNotFoundException at its ownership lookup) is UNKNOWN rule=ZERO,
     * NOT NO_RECEIPTS, because the classifier gives NO_RECEIPTS only when nothing was thrown. It
     * takes the adapter's classified branch and still carries counts, with short delivery
     * unavailable because the workflow threw. */
    @Test void eventCountsProductionThrowBeforeAnyCallIsUnknownZeroWithCounts() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                return harness.service(com.studysnap.backend.service.GeneratedQuizService.class).generate(
                        java.util.UUID.nameUUIDFromBytes((item.caseId() + ":removed-note")
                                .getBytes(StandardCharsets.UTF_8)).toString(),
                        harness.userId, item.requestedQuestionCount(), item.noteLevel().name()).questions();
            }
        };
        StubFactory transport = new StubFactory(false);
        CaseArmOutcome outcome = run(adapter, transport);
        assertThat(transport.forwarded).isEmpty();
        assertThat(outcome.attempts()).isEmpty();
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.failureClass()).isEqualTo(UNKNOWN);
        assertThat(outcome.failureEvidence()).contains("thrown=NoteNotFoundException", "terminals=none",
                "rule=ZERO");
        assertEventCounts(outcome, 0, 0, 0, 0, 0, null, COUNTS_THREW);
    }

    @Test void eventCountsHarnessFailureIsUnavailableNotZero() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(MALFORMED_LOG);
                return List.of();
            }
        };
        CaseArmOutcome outcome = run(adapter, new StubFactory(false));
        assertThat(outcome.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(outcome.eventCounts()).isEqualTo(EventCounts.harnessFailure());
    }

    /** INCONCLUSIVE rows carry no counts: the stopped-ledger blank body (the adapter attached counts
     * and classify drops them), the non-quiescent batch and the signal mismatch. */
    @Test void eventCountsAreDroppedForInconclusiveRows() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            CaseArmOutcome blank = run(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override String valid(JsonNode body) { return BLANK_BODY; }
            });
            assertThat(blank.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
            assertThat(blank.eventCounts()).isNull();
        }
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter mismatch = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                        "action=llm_call operation=note_lib_adaptive_quiz route=INTERACTIVE_QUIZ "
                                + "model=gpt-6-luna attempt=1 outcome=SUCCESS");
                return List.of();
            }
        };
        CaseArmOutcome signal = run(mismatch, new StubFactory(false));
        assertThat(signal.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        assertThat(signal.eventCounts()).isNull();
        CountDownLatch hold = new CountDownLatch(1);
        AbstractClassAAdapter late = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                harness.installBatchExecutor(1);
                harness.batchExecutor().execute(() -> {
                    try { hold.await(); }
                    catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
                });
                return List.of();
            }
            @Override protected Duration quiescenceBound() { return Duration.ofMillis(100); }
        };
        try {
            CaseArmOutcome quiet = run(late, new StubFactory(false));
            assertThat(quiet.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
            assertThat(quiet.eventCounts()).isNull();
        } finally {
            hold.countDown();
        }
    }

    /** Two cases in one run: only the first has a replacement; the second never inherits it. */
    @Test void eventCountsTwoCasesInOneRunStayIsolated() throws Exception {
        AbstractClassAAdapter first = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        AbstractClassAAdapter second = adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1));
        List<CaseArmOutcome> outcomes = runCases(List.of(first, second), inconsistentFirstCallOnly(), MODEL,
                tempDir.resolve("two-cases")).outcomes();
        assertThat(outcomes).extracting(CaseArmOutcome::state)
                .containsExactly(CaseArmOutcome.State.COMPLETE, CaseArmOutcome.State.COMPLETE);
        assertEventCounts(outcomes.get(0), 1, 0, 1, 0, 0, 0);
        assertEventCounts(outcomes.get(1), 0, 0, 0, 0, 0, 0);
    }

    /** The same adapter instance runs arm A then arm B: each invocation counts only its own events,
     * and a thrown arm-B invocation never reuses arm A's delivered list for short delivery. */
    @Test void eventCountsArmBInvocationCountsOnlyItsOwnEvents() throws Exception {
        AbstractClassAAdapter teacher = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        CaseArmOutcome armA = runCases(List.of(teacher), consistency(1, true), MODEL,
                tempDir.resolve("arm-a")).outcomes().getFirst();
        assertEventCounts(armA, 2, 0, 1, 0, 1, 1);
        CaseArmOutcome armB = runCases(List.of(teacher), new StubFactory(false), COUNTS_ARM_B_MODEL,
                tempDir.resolve("arm-b")).outcomes().getFirst();
        assertEventCounts(armB, 0, 0, 0, 0, 0, 0);
        AbstractClassAAdapter interview = adapter(caseFor(ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, 1));
        CaseArmOutcome cleanA = runCases(List.of(interview), new StubFactory(false), MODEL,
                tempDir.resolve("interview-a")).outcomes().getFirst();
        assertEventCounts(cleanA, 0, 0, 0, 0, 0, 0);
        CaseArmOutcome thrownB = runCases(List.of(interview), consistency(1, true), COUNTS_ARM_B_MODEL,
                tempDir.resolve("interview-b")).outcomes().getFirst();
        assertEventCounts(thrownB, 2, 0, 1, 0, 1, null, COUNTS_THREW);
    }

    /** Counts change no outcome component, no summary.json byte and no delivered-output byte. */
    @Test void eventCountsChangeNoOutcomeSummaryOrDeliveredOutputBytes() throws Exception {
        List<List<CaseArmOutcome>> runs = new ArrayList<>();
        List<byte[]> summaries = new ArrayList<>();
        List<byte[]> deliveredFiles = new ArrayList<>();
        for (boolean strip : List.of(false, true)) {
            AbstractClassAAdapter teacher = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
            AbstractClassAAdapter note = adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1));
            List<StageRunner.CaseCall> cases = strip
                    ? List.of(strippedOfCounts(teacher), strippedOfCounts(note)) : List.of(teacher, note);
            Path output = tempDir.resolve(strip ? "stripped" : "populated");
            StageRunner.RunSummary summary = runCases(cases, inconsistentFirstCallOnly(), MODEL, output);
            runs.add(summary.outcomes());
            summaries.add(java.nio.file.Files.readAllBytes(output.resolve("summary.json")));
            DeliveredOutputs.write(output.resolve("delivered-outputs.jsonl"), "LUNA", 0, summary.outcomes(),
                    Map.of(teacher.id(), "TEACHER_QUIZ", note.id(), "NOTE_ADAPTIVE"),
                    Map.of(teacher.id(), "row-a", note.id(), "row-b"), summary.deliveredByCase());
            deliveredFiles.add(java.nio.file.Files.readAllBytes(output.resolve("delivered-outputs.jsonl")));
        }
        assertThat(runs.get(0)).allSatisfy(outcome -> assertThat(outcome.eventCounts()).isNotNull());
        assertThat(runs.get(1)).allSatisfy(outcome -> assertThat(outcome.eventCounts()).isNull());
        assertThat(runs.get(0)).hasSameSizeAs(runs.get(1));
        for (int index = 0; index < runs.get(0).size(); index++)
            for (java.lang.reflect.RecordComponent component : CaseArmOutcome.class.getRecordComponents())
                if (!"eventCounts".equals(component.getName()))
                    assertThat(component.getAccessor().invoke(runs.get(0).get(index))).as(component.getName())
                            .isEqualTo(component.getAccessor().invoke(runs.get(1).get(index)));
        assertThat(summaries.get(0)).isEqualTo(summaries.get(1));
        assertThat(deliveredFiles.get(0)).isEqualTo(deliveredFiles.get(1));
    }

    // ---- AX-4b: the counts persisted in the Stage 1 row and in each recheck repeat ----
    private static final String COUNTS_FAKE_KEY = "fake-offline-key";
    private static final String COUNTS_ARM = "LUNA";
    private static final String COUNTS_HASH = "c".repeat(64);
    private static final String COUNTS_HEAD = "d".repeat(40);
    private static final String COUNTS_KEY_NAME = "eventCounts";
    private static final String COUNTS_RECEIPT = "receipt.json";

    /** Builds the Stage 1 receipt from a real run, writes it and reads it back through the strict reader. */
    private static Stage1Receipt persistedReceipt(StageRunner.RunSummary run, List<AbstractClassAAdapter> adapters,
            Path directory) throws Exception {
        Map<String, String> workflows = new java.util.LinkedHashMap<>();
        Map<String, String> hashes = new java.util.LinkedHashMap<>();
        for (AbstractClassAAdapter adapter : adapters) {
            workflows.put(adapter.id(), adapter.item.workflow().name());
            hashes.put(adapter.id(), "row-" + adapter.id());
        }
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, COUNTS_HASH, COUNTS_HEAD),
                COUNTS_ARM, MODEL, StageCapLedger.Stage.STAGE_1, java.time.Instant.EPOCH, "case-set", hashes,
                workflows, run);
        Path file = directory.resolve(COUNTS_RECEIPT);
        receipt.write(file);
        Stage1Receipt read = Stage1Receipt.read(file);
        assertThat(read).isEqualTo(receipt);
        return read;
    }

    private Stage1Receipt.CaseRow persistedRow(AbstractClassAAdapter adapter, StubFactory transport, String model,
            Path directory) throws Exception {
        StageRunner.RunSummary run = runCases(List.of(adapter), transport, model, directory);
        Stage1Receipt.CaseRow row = persistedReceipt(run, List.of(adapter), directory).cases().getFirst();
        CaseArmOutcome outcome = run.outcomes().getFirst();
        assertThat(row.state()).isEqualTo(outcome.state());
        assertThat(row.eventCounts()).as("persisted counts of %s", outcome.caseArmId()).isEqualTo(outcome.eventCounts());
        return row;
    }

    /** Re-reads a persisted row as an outcome whose attempts are the row's own persisted call signals, so
     * the AX-4a assertion also checks the persisted counts against the persisted cretry and wrapper groups. */
    private static CaseArmOutcome asOutcome(Stage1Receipt.CaseRow row) {
        List<AttemptOutcome> attempts = row.llmCalls().stream().map(call -> new AttemptOutcome(call.groupId(),
                call.attempt(), AttemptOutcome.Kind.OK, false, BigDecimal.ZERO, BigDecimal.ZERO)).toList();
        return new CaseArmOutcome(row.id(), attempts, row.firstAttemptClean(), row.finalSuccess(), false,
                row.failureClass(), row.state(), row.conservativeUsd(), row.billedUsd(), null, null,
                row.eventCounts());
    }

    private static void assertPersistedCounts(Stage1Receipt.CaseRow row, Integer validator, Integer provider,
            Integer consistency, Integer wrapper, Integer omissions, Integer shortDelivery, String... reasons) {
        assertThat(row.state()).isNotEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        assertEventCounts(asOutcome(row), validator, provider, consistency, wrapper, omissions, shortDelivery,
                reasons);
    }

    /** Stage 1 column, COMPLETE and FAILED, for every sequential adapter: the persisted row carries the
     * outcome's own counts and they survive the strict write and read. */
    @Test void eventCountsPersistInTheStage1RowForEverySequentialAdapter() throws Exception {
        for (ClassACaseManifest.Workflow workflow : COUNTS_SEQUENTIAL) {
            Stage1Receipt.CaseRow recovered = persistedRow(adapter(caseFor(workflow, 1)), consistency(1, false),
                    MODEL, tempDir.resolve("persist-recovered-" + workflow));
            assertThat(recovered.state()).as(workflow.name()).isEqualTo(CaseArmOutcome.State.COMPLETE);
            assertPersistedCounts(recovered, 1, 0, 1, 0, 0, 0);
            Stage1Receipt.CaseRow omitted = persistedRow(adapter(caseFor(workflow, 1)), consistency(1, true),
                    MODEL, tempDir.resolve("persist-omitted-" + workflow));
            assertThat(omitted.state()).as(workflow.name()).isEqualTo(CaseArmOutcome.State.FAILED);
            if (workflow == ClassACaseManifest.Workflow.INTERVIEW_PRACTICE)
                assertPersistedCounts(omitted, 2, 0, 1, 0, 1, null, COUNTS_THREW);
            else assertPersistedCounts(omitted, 2, 0, 1, 0, 1, 1);
        }
    }

    /** Two cases in one run keep their own rows; arm B never rewrites arm A's receipt; the wrapper and
     * consistency retries stay separate; the thrown, harness and INCONCLUSIVE paths persist as unavailable
     * or not recorded, never as zero. */
    @Test void eventCountsPersistPerRowPerArmAndAsUnavailableOnTheUnavailablePaths() throws Exception {
        AbstractClassAAdapter first = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        AbstractClassAAdapter second = adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1));
        Path both = tempDir.resolve("persist-two");
        StageRunner.RunSummary run = runCases(List.of(first, second), inconsistentFirstCallOnly(), MODEL, both);
        List<Stage1Receipt.CaseRow> rows = persistedReceipt(run, List.of(first, second), both).cases();
        assertPersistedCounts(rows.get(0), 1, 0, 1, 0, 0, 0);
        assertPersistedCounts(rows.get(1), 0, 0, 0, 0, 0, 0);

        AbstractClassAAdapter teacher = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
        Path armA = tempDir.resolve("persist-arm-a");
        assertPersistedCounts(persistedRow(teacher, consistency(1, true), MODEL, armA), 2, 0, 1, 0, 1, 1);
        byte[] armABytes = java.nio.file.Files.readAllBytes(armA.resolve(COUNTS_RECEIPT));
        assertPersistedCounts(persistedRow(teacher, new StubFactory(false), COUNTS_ARM_B_MODEL,
                tempDir.resolve("persist-arm-b")), 0, 0, 0, 0, 0, 0);
        assertThat(java.nio.file.Files.readAllBytes(armA.resolve(COUNTS_RECEIPT))).isEqualTo(armABytes);

        assertPersistedCounts(persistedRow(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1)),
                new ConsistencyStubFactory(1, false, 200, 200, false, true), MODEL,
                tempDir.resolve("persist-wrapper")), 1, 0, 1, 1, 0, 0);

        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        AbstractClassAAdapter thrown = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                throw new SyntheticWiringFailure();
            }
        };
        Path thrownDir = tempDir.resolve("persist-thrown");
        assertPersistedCounts(persistedRow(thrown, new StubFactory(false), MODEL, thrownDir),
                0, 0, 0, 0, 0, null, COUNTS_THREW);
        assertThat(java.nio.file.Files.readString(thrownDir.resolve(COUNTS_RECEIPT)))
                .contains("\"shortDelivery\":null", COUNTS_THREW);

        ClassACaseManifest.Case noteItem = caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1);
        AbstractClassAAdapter harnessFailure = new AbstractClassAAdapter(noteItem, noteItem.workflow()) {
            @Override protected List<com.studysnap.backend.dto.QuizItem> invoke(ClassAServiceHarness harness) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(MALFORMED_LOG);
                return List.of();
            }
        };
        assertThat(persistedRow(harnessFailure, new StubFactory(false), MODEL,
                tempDir.resolve("persist-harness")).eventCounts()).isEqualTo(EventCounts.harnessFailure());

        Path blankDir = tempDir.resolve("persist-blank");
        Stage1Receipt.CaseRow blank = persistedRow(adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1)),
                new StubFactory(false) {
                    @Override String valid(JsonNode body) { return BLANK_BODY; }
                }, MODEL, blankDir);
        assertThat(blank.state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        assertThat(blank.eventCounts()).isNull();
        assertThat(java.nio.file.Files.readString(blankDir.resolve(COUNTS_RECEIPT))).doesNotContain(COUNTS_KEY_NAME);
    }

    /** A manifest 400 persists as one provider rejection: Teacher propagates it (short delivery
     * unavailable, never 0 or 10), Note swallows it (5 of 5 short). */
    @Test void eventCountsPersistAProviderRejectionForThrownAndSwallowedWorkflows() throws Exception {
        for (ClassACaseManifest.Workflow workflow : List.of(
                ClassACaseManifest.Workflow.TEACHER_QUIZ, ClassACaseManifest.Workflow.NOTE_ADAPTIVE)) {
            Stage1Receipt.CaseRow row = persistedRow(adapter(caseFor(workflow, 1)), new StubFactory(false) {
                @Override int status() { return 400; }
                @Override String valid(JsonNode body) { return ERROR_ENVELOPE; }
            }, MODEL, tempDir.resolve("persist-rejection-" + workflow));
            assertThat(row.state()).as(workflow.name()).isEqualTo(CaseArmOutcome.State.FAILED);
            assertThat(row.llmCalls()).extracting(Stage1Receipt.Signal::httpStatus).containsExactly(400);
            if (workflow == ClassACaseManifest.Workflow.TEACHER_QUIZ)
                assertPersistedCounts(row, 0, 1, 0, 0, 0, null, COUNTS_THREW);
            else assertPersistedCounts(row, 0, 1, 0, 0, 0, 5);
        }
    }

    /** The persisted receipt differs from a counts-free run's receipt only by the eventCounts keys. */
    @Test void eventCountsChangeNoOtherPersistedReceiptByte() throws Exception {
        List<JsonNode> trees = new ArrayList<>();
        for (boolean strip : List.of(false, true)) {
            AbstractClassAAdapter teacher = adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1));
            AbstractClassAAdapter note = adapter(caseFor(ClassACaseManifest.Workflow.NOTE_ADAPTIVE, 1));
            List<StageRunner.CaseCall> cases = strip
                    ? List.of(strippedOfCounts(teacher), strippedOfCounts(note)) : List.of(teacher, note);
            Path output = tempDir.resolve(strip ? "receipt-stripped" : "receipt-populated");
            StageRunner.RunSummary run = runCases(cases, inconsistentFirstCallOnly(), MODEL, output);
            persistedReceipt(run, List.of(teacher, note), output);
            String text = java.nio.file.Files.readString(output.resolve(COUNTS_RECEIPT));
            assertThat(text.split("\"" + COUNTS_KEY_NAME + "\"", -1)).hasSize(strip ? 1 : 3);
            ObjectNode tree = (ObjectNode) json.readTree(text);
            tree.remove("endedAt");
            for (JsonNode row : tree.path("cases")) ((ObjectNode) row).remove(COUNTS_KEY_NAME);
            trees.add(tree);
        }
        assertThat(trees.get(0)).isEqualTo(trees.get(1));
    }

    private StubFactory consistencyByOrdinal(Set<Integer> badMain, Set<Integer> badRetry) {
        return new StubFactory(false) {
            @Override String valid(JsonNode body) throws IOException {
                String response = super.valid(body);
                boolean retry = body.path("text").path("format").path("name").asText().endsWith(CONSISTENCY_SUFFIX);
                if (!(retry ? badRetry : badMain).contains(forwarded.size())) return response;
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

    /** Recheck column: a real Teacher adapter through RecheckRunner.runOffline. The original omits a
     * replacement (2,0,1,0,1,1); repeat 1 recovers one (1,0,1,0,0,0); repeat 2 is clean (zeros). Each
     * repeat carries its own invocation's counts, never the original's and never a sum, and the
     * original receipt is not rewritten. */
    @Test void eventCountsPersistPerRecheckRepeatAndNeverIntoTheOriginal() throws Exception {
        ClassACaseManifest.Case item = caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1);
        AbstractClassAAdapter original = adapter(item);
        FreezeRecord record = new FreezeRecord(COUNTS_HEAD, COUNTS_HASH, COUNTS_HASH, Map.of(), Map.of(),
                Map.of(COUNTS_ARM, new FreezeRecord.Arm(MODEL, List.of(item.workflow().name()))),
                Map.of(item.workflow().name(), MODEL), java.time.LocalDate.of(2026, 12, 9), Set.of(SCHEMA_OR_PARSE));
        FreezeGuard.Verified freeze = FreezeGuard.dryEvidence(record, COUNTS_HASH, COUNTS_HEAD);
        StubFactory transport = consistencyByOrdinal(Set.of(1, 3), Set.of(2));
        Map<StageCapLedger.Stage, BigDecimal> caps = Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN);
        StageCapLedger ledger = new StageCapLedger(caps);
        java.util.function.Function<Path, StageRunner.RunInput> input = output -> new StageRunner.RunInput(MODEL,
                COUNTS_FAKE_KEY, StageCapLedger.Stage.STAGE_1, caps,
                Map.of(original.cellId(), new ForecastReservation(1_000, 1_000, PRICE, PRICE, PRICE)),
                PRICE, PRICE, null, output);
        Path originalDir = tempDir.resolve("recheck-original");
        StageRunner.RunSummary run = StageRunner.run(input.apply(originalDir), transport, List.of(original), ledger);
        String rowHash = "row-" + item.caseId();
        DeliveredOutputs.Written written = DeliveredOutputs.write(originalDir.resolve("delivered-outputs.jsonl"),
                COUNTS_ARM, 0, run.outcomes(), Map.of(item.caseId(), item.workflow().name()),
                Map.of(item.caseId(), rowHash), run.deliveredByCase());
        Stage1Receipt receipt = Stage1Receipt.fromRun(freeze, COUNTS_ARM, MODEL, StageCapLedger.Stage.STAGE_1,
                java.time.Instant.EPOCH, "case-set", Map.of(item.caseId(), rowHash),
                Map.of(item.caseId(), item.workflow().name()), run, written);
        Path receiptFile = originalDir.resolve(COUNTS_RECEIPT);
        receipt.write(receiptFile);
        byte[] originalBytes = java.nio.file.Files.readAllBytes(receiptFile);
        Stage1Receipt.CaseRow originalRow = receipt.cases().getFirst();
        assertThat(originalRow.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertPersistedCounts(originalRow, 2, 0, 1, 0, 1, 1);

        Path outputRoot = tempDir.resolve("recheck-repeats");
        RecheckReceipt rechecks = RecheckRunner.runOffline(input.apply(tempDir.resolve("recheck-unused")),
                () -> List.of(adapter(caseFor(ClassACaseManifest.Workflow.TEACHER_QUIZ, 1))),
                Map.of(item.caseId(), rowHash), Stage1Receipt.read(receiptFile), written.path(), ledger,
                Map.of(item.caseId(), BigDecimal.ONE), outputRoot, transport, freeze);
        List<RecheckReceipt.Repeat> repeats = rechecks.cases().getFirst().repeats();
        assertThat(repeats).extracting(RecheckReceipt.Repeat::protocolDeviation).containsOnlyNulls();
        assertThat(repeats).extracting(RecheckReceipt.Repeat::finalFailureClass).containsOnlyNulls();
        assertThat(repeats.get(0).eventCounts()).isEqualTo(new EventCounts(1, 0, 1, 0, 0, 0, null, List.of(COUNTS_DEDUP)));
        assertThat(repeats.get(1).eventCounts()).isEqualTo(new EventCounts(0, 0, 0, 0, 0, 0, null, List.of(COUNTS_DEDUP)));
        assertThat(transport.forwarded).hasSize(5);
        assertThat(RecheckReceipt.read(outputRoot.resolve("recheck-receipt.json"))).isEqualTo(rechecks);
        assertThat(java.nio.file.Files.readAllBytes(receiptFile)).isEqualTo(originalBytes);
        assertThat(receipt.cases().getFirst().eventCounts()).isEqualTo(originalRow.eventCounts());
    }
}
