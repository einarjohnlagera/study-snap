package com.studysnap.backend.service.impl;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.config.OpenAiPromptResources;
import com.studysnap.backend.config.StudySnapProperties;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.entity.AskCompanionTurn;
import com.studysnap.backend.exception.AskCompanionUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OpenAiAskCompanionLlmServiceTest {
    private static final String CRITIQUE_MODEL = "gpt-4.1-mini-test";
    private static final String COMPANION_OVERVIEW = "Backend foundations only.";
    private static final String UNRELATED_QUESTION = "Who is the president?";
    @Mock
    private RestClient restClient;
    @Mock
    private RestClient.RequestBodyUriSpec requestSpec;
    @Mock
    private RestClient.ResponseSpec responseSpec;

    private ObjectMapper objectMapper;
    private StudySnapProperties properties;
    private OpenAiAskCompanionLlmService service;
    private Logger serviceLogger;
    private Level previousLevel;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        properties = new StudySnapProperties();
        properties.getLlm().getApi().setApiKey("test-api-key");
        properties.getSettings().setModelCritique(CRITIQUE_MODEL);
        objectMapper = new ObjectMapper();
        service = new OpenAiAskCompanionLlmService(
                properties,
                objectMapper,
                restClient,
                prompts()
        );
        serviceLogger = (Logger) org.slf4j.LoggerFactory.getLogger(OpenAiAskCompanionLlmService.class);
        previousLevel = serviceLogger.getLevel();
        appender = new ListAppender<>();
        appender.start();
        serviceLogger.addAppender(appender);
        serviceLogger.setLevel(Level.INFO);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(appender);
        serviceLogger.setLevel(previousLevel);
        appender.stop();
    }

    @Test
    void answerUsesCritiqueModelAndGroundedCompanionPrompt() throws Exception {
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        when(restClient.post()).thenReturn(requestSpec);
        when(requestSpec.uri("/responses")).thenReturn(requestSpec);
        when(requestSpec.body(bodyCaptor.capture())).thenReturn(requestSpec);
        when(requestSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenReturn("""
                {"output_text":"{\\\"answer\\\":\\\"The guide says to practice retrieval after each section.\\\"}"}
                """);
        CompanionContent companion = new CompanionContent(
                COMPANION_OVERVIEW,
                "Practice retrieval after each section.",
                "Avoid passive reading.",
                null,
                List.of(),
                List.of()
        );

        String answer = service.answer(companion, List.<AskCompanionTurn>of(), UNRELATED_QUESTION);

        assertThat(answer).isEqualTo("The guide says to practice retrieval after each section.");
        JsonNode request = objectMapper.readTree(bodyCaptor.getValue());
        assertThat(request.path("model").asText()).isEqualTo(CRITIQUE_MODEL);
        String serializedInput = request.path("input").toString();
        assertThat(serializedInput)
                .contains(COMPANION_OVERVIEW)
                .contains(UNRELATED_QUESTION)
                .contains("Use only this authored content")
                .contains("do not use outside knowledge");
    }

    @Test
    void answerSendsPriorAssistantTurnsAsOutputTextNotInputText() throws Exception {
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        when(restClient.post()).thenReturn(requestSpec);
        when(requestSpec.uri("/responses")).thenReturn(requestSpec);
        when(requestSpec.body(bodyCaptor.capture())).thenReturn(requestSpec);
        when(requestSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenReturn("""
                {"output_text":"{\\\"answer\\\":\\\"Follow-up answer.\\\"}"}
                """);
        CompanionContent companion = new CompanionContent(
                COMPANION_OVERVIEW,
                "Practice retrieval after each section.",
                "Avoid passive reading.",
                null,
                List.of(),
                List.of()
        );
        List<AskCompanionTurn> turnHistory = List.of(
                new AskCompanionTurn("First question?", "First answer.", OffsetDateTime.now())
        );

        service.answer(companion, turnHistory, "Follow-up question?");

        JsonNode request = objectMapper.readTree(bodyCaptor.getValue());
        JsonNode input = request.path("input");
        JsonNode assistantMessage = null;
        JsonNode userFollowUpMessage = null;
        for (JsonNode message : input) {
            String text = message.path("content").path(0).path("text").asText();
            if ("assistant".equals(message.path("role").asText())) {
                assistantMessage = message;
            } else if ("Follow-up question?".equals(text)) {
                userFollowUpMessage = message;
            }
        }

        assertThat(assistantMessage).isNotNull();
        assertThat(assistantMessage.path("content").path(0).path("type").asText()).isEqualTo("output_text");
        assertThat(userFollowUpMessage).isNotNull();
        assertThat(userFollowUpMessage.path("content").path(0).path("type").asText()).isEqualTo("input_text");
    }

    @Test
    void successfulAnswerLogsOneCompleteCallWithUsage() throws Exception {
        stubResponse(response("Grounded answer.", true));

        assertThat(service.answer(companion(), List.of(), "Question?")).isEqualTo("Grounded answer.");

        assertThat(llmCallLines()).singleElement().satisfies(line -> assertThat(line).matches(
                "^action=llm_call operation=note_lib_ask_companion_answer route=CRITIQUE "
                        + "model=gpt-4\\.1-mini-test tier=n/a latency_ms=\\d+ attempt=1 outcome=SUCCESS "
                        + "input_tokens=17 output_tokens=5 cached_tokens=3 reasoning_tokens=2$"));
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.INFO);
    }

    @Test
    void httpErrorLogsNullTokensWithoutChangingException() {
        stubFailure(httpError("UPSTREAM_ERROR_BODY_SENTINEL"));

        assertUnavailable();

        assertCall("HTTP_ERROR");
    }

    @Test
    void socketTimeoutLogsTimeout() {
        stubFailure(new ResourceAccessException("request failed", new SocketTimeoutException("timed out")));

        assertUnavailable();

        assertCall("TIMEOUT");
    }

    @Test
    void otherRestClientErrorLogsHttpError() {
        stubFailure(new ResourceAccessException("request failed"));

        assertUnavailable();

        assertCall("HTTP_ERROR");
    }

    @Test
    void malformedResponsesEachLogSchemaOrParse() throws Exception {
        for (String body : List.of(" ", "not JSON", response("  ", false), "{}", response(null, false))) {
            appender.list.clear();
            stubResponse(body);

            assertUnavailable();

            assertCall("SCHEMA_OR_PARSE");
        }
    }

    @Test
    void nullBodyLogsSchemaOrParse() {
        stubResponse(null);

        assertUnavailable();

        assertCall("SCHEMA_OR_PARSE");
    }

    @Test
    void missingModelOrApiKeyDoesNotCallHttpOrLog() {
        properties.getSettings().setModelCritique(" ");
        assertUnavailable();
        properties.getSettings().setModelCritique(CRITIQUE_MODEL);
        properties.getLlm().getApi().setApiKey(" ");
        assertUnavailable();

        assertThat(llmCallLines()).isEmpty();
        verifyNoInteractions(restClient);
    }

    @Test
    void requestSerializationFailureDoesNotCallHttpOrLog() throws Exception {
        ObjectMapper failingMapper = new ObjectMapper() {
            @Override
            public String writeValueAsString(Object value) throws JsonProcessingException {
                if (value instanceof ObjectNode) {
                    throw new JsonProcessingException("serialization failed") {};
                }
                return super.writeValueAsString(value);
            }
        };
        service = new OpenAiAskCompanionLlmService(properties, failingMapper, restClient, prompts());

        assertUnavailable();

        assertThat(appender.list).isEmpty();
        verifyNoInteractions(restClient);
    }

    @Test
    void noCallEventContainsLearnerPromptAnswerKeyOrUpstreamBody() throws Exception {
        String overview = "OVERVIEW_PRIVATE_SENTINEL";
        String historyQuestion = "HISTORY_QUESTION_PRIVATE_SENTINEL";
        String historyAnswer = "HISTORY_ANSWER_PRIVATE_SENTINEL";
        String question = "NEW_QUESTION_PRIVATE_SENTINEL";
        String answer = "MODEL_ANSWER_PRIVATE_SENTINEL";
        String apiKey = "API_KEY_PRIVATE_SENTINEL";
        String system = "SYSTEM_PROMPT_PRIVATE_SENTINEL";
        String developer = "DEVELOPER_PROMPT_PRIVATE_SENTINEL";
        String errorBody = "UPSTREAM_BODY_PRIVATE_SENTINEL";
        List<String> sentinels = List.of(overview, historyQuestion, historyAnswer, question,
                answer, apiKey, system, developer, errorBody);
        properties.getLlm().getApi().setApiKey(apiKey);
        service = new OpenAiAskCompanionLlmService(properties, objectMapper, restClient,
                prompts(system, developer + " {COMPANION_CONTENT}"));
        CompanionContent privateCompanion = new CompanionContent(overview, "Guidance", "Caution", null,
                List.of(), List.of());
        List<AskCompanionTurn> history = List.of(
                new AskCompanionTurn(historyQuestion, historyAnswer, OffsetDateTime.now()));
        when(restClient.post()).thenReturn(requestSpec);
        when(requestSpec.uri("/responses")).thenReturn(requestSpec);
        when(requestSpec.body(org.mockito.ArgumentMatchers.anyString())).thenReturn(requestSpec);
        when(requestSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class))
                .thenReturn(response(answer, true))
                .thenReturn(" ")
                .thenReturn("not JSON")
                .thenReturn("{}")
                .thenReturn(response("  ", false))
                .thenReturn(response(null, false))
                .thenThrow(httpError(errorBody))
                .thenThrow(new ResourceAccessException("transport " + errorBody,
                        new SocketTimeoutException("timeout " + errorBody)))
                .thenThrow(new ResourceAccessException("transport " + errorBody));

        assertThat(service.answer(privateCompanion, history, question)).isEqualTo(answer);
        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> service.answer(privateCompanion, history, question))
                    .isInstanceOf(AskCompanionUnavailableException.class);
        }

        assertThat(appender.list).hasSize(9);
        for (ILoggingEvent event : appender.list) {
            assertThat(event.getThrowableProxy()).isNull();
            for (String sentinel : sentinels) {
                assertThat(event.getFormattedMessage()).doesNotContain(sentinel);
                for (Object argument : event.getArgumentArray()) {
                    assertThat(String.valueOf(argument)).doesNotContain(sentinel);
                }
            }
        }
    }

    @Test
    void callFieldOrderMatchesStudyPackCallFormat() throws Exception {
        stubResponse(response("Grounded answer.", false));

        service.answer(companion(), List.of(), "Question?");

        String studyPackFormat = "action=llm_call operation={} route={} model={} tier={} latency_ms={} "
                + "attempt={} outcome={} input_tokens={} output_tokens={} cached_tokens={} reasoning_tokens={}";
        assertThat(keys(llmCallLines().getFirst())).containsExactlyElementsOf(keys(studyPackFormat));
    }

    private void stubResponse(String body) {
        when(restClient.post()).thenReturn(requestSpec);
        when(requestSpec.uri("/responses")).thenReturn(requestSpec);
        when(requestSpec.body(org.mockito.ArgumentMatchers.anyString())).thenReturn(requestSpec);
        when(requestSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenReturn(body);
    }

    private void stubFailure(RuntimeException failure) {
        when(restClient.post()).thenReturn(requestSpec);
        when(requestSpec.uri("/responses")).thenReturn(requestSpec);
        when(requestSpec.body(org.mockito.ArgumentMatchers.anyString())).thenReturn(requestSpec);
        when(requestSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenThrow(failure);
    }

    private String response(String answer, boolean withUsage) throws Exception {
        var response = objectMapper.createObjectNode();
        response.put("output_text", objectMapper.writeValueAsString(
                objectMapper.createObjectNode().put("answer", answer)));
        if (withUsage) {
            var usage = response.putObject("usage");
            usage.put("input_tokens", 17);
            usage.put("output_tokens", 5);
            usage.putObject("input_tokens_details").put("cached_tokens", 3);
            usage.putObject("output_tokens_details").put("reasoning_tokens", 2);
        }
        return objectMapper.writeValueAsString(response);
    }

    private HttpServerErrorException httpError(String body) {
        return HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "upstream",
                HttpHeaders.EMPTY, body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private CompanionContent companion() {
        return new CompanionContent(COMPANION_OVERVIEW, "Guidance", "Caution", null, List.of(), List.of());
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> service.answer(companion(), List.of(), "Question?"))
                .isInstanceOf(AskCompanionUnavailableException.class);
    }

    private void assertCall(String outcome) {
        assertThat(llmCallLines()).singleElement().satisfies(line -> assertThat(line).matches(
                "^action=llm_call operation=note_lib_ask_companion_answer route=CRITIQUE "
                        + "model=gpt-4\\.1-mini-test tier=n/a latency_ms=\\d+ attempt=1 outcome="
                        + outcome + " input_tokens=null output_tokens=null cached_tokens=null reasoning_tokens=null$"));
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.INFO);
    }

    private List<String> llmCallLines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.startsWith("action=llm_call ")).toList();
    }

    private List<String> keys(String line) {
        Matcher matcher = Pattern.compile("(?:^| )([a-z_]+)=").matcher(line);
        List<String> result = new ArrayList<>();
        while (matcher.find()) {
            result.add(matcher.group(1));
        }
        return result;
    }

    private OpenAiPromptResources prompts() {
        return prompts("Answer only from the Companion and do not use outside knowledge.",
                "Use only this authored content: {COMPANION_CONTENT}");
    }

    private OpenAiPromptResources prompts(String system, String developer) {
        return new OpenAiPromptResources(
                "system",
                "developer",
                objectMapper.createObjectNode(),
                "note system",
                "note developer",
                "companion system",
                "companion developer",
                "challenge system",
                "challenge developer",
                "board system",
                "board developer",
                "teacher system",
                "teacher developer",
                "adaptive system",
                "adaptive developer",
                "interview system",
                "interview developer",
                "critique system",
                "critique developer",
                system,
                developer,
                "long system",
                "long developer"
        );
    }
}
