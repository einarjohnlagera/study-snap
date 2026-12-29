package com.studysnap.backend.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.config.OpenAiPromptResources;
import com.studysnap.backend.config.StudySnapProperties;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.entity.AskCompanionTurn;
import com.studysnap.backend.exception.AskCompanionUnavailableException;
import com.studysnap.backend.service.AskCompanionLlmService;
import com.studysnap.backend.service.LlmModelRouter;
import com.studysnap.backend.service.model.LlmRoute;
import com.studysnap.backend.util.LlmResponseUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@ConditionalOnProperty(prefix = "studysnap.llm.api", name = "provider", havingValue = "openai", matchIfMissing = true)
public class OpenAiAskCompanionLlmService implements AskCompanionLlmService {
    private static final Logger log = LoggerFactory.getLogger(OpenAiAskCompanionLlmService.class);
    private static final String RESPONSES_PATH = "/responses";
    private static final String SCHEMA_NAME = "note_lib_ask_companion_answer";
    private static final String LLM_CALL_LOG_FORMAT = "action=llm_call operation={} route={} model={} tier={} "
            + "latency_ms={} attempt={} outcome={} input_tokens={} output_tokens={} cached_tokens={} reasoning_tokens={}";
    private static final String OUTCOME_SUCCESS = "SUCCESS";
    private static final String OUTCOME_HTTP_ERROR = "HTTP_ERROR";
    private static final String OUTCOME_TIMEOUT = "TIMEOUT";
    private static final String OUTCOME_SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String COMPANION_PLACEHOLDER = "{COMPANION_CONTENT}";
    private static final String ROLE_USER = "user";
    private static final String ROLE_ASSISTANT = "assistant";

    private final StudySnapProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final OpenAiPromptResources promptResources;

    public OpenAiAskCompanionLlmService(
            StudySnapProperties properties,
            ObjectMapper objectMapper,
            RestClient restClient,
            OpenAiPromptResources promptResources
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
        this.promptResources = promptResources;
    }

    @Override
    public String answer(CompanionContent companion, List<AskCompanionTurn> turnHistory, String question) {
        try {
            ObjectNode request = buildRequest(companion, turnHistory, question);
            String requestBody = objectMapper.writeValueAsString(request);
            String model = request.path("model").asText();
            JsonNode responseJson = null;
            String outcome = OUTCOME_SCHEMA_OR_PARSE;
            long startedAt = System.nanoTime();
            try {
                String responseBody = restClient.post()
                        .uri(RESPONSES_PATH)
                        .body(requestBody)
                        .retrieve()
                        .body(String.class);
                if (responseBody == null || responseBody.isBlank()) {
                    throw new AskCompanionUnavailableException();
                }
                responseJson = objectMapper.readTree(responseBody);
                String payload = LlmResponseUtils.findOutputJson(responseJson)
                        .orElseThrow(AskCompanionUnavailableException::new);
                PromptAnswer parsed = objectMapper.readValue(payload, PromptAnswer.class);
                if (parsed.answer() == null || parsed.answer().isBlank()) {
                    throw new AskCompanionUnavailableException();
                }
                String answer = parsed.answer().trim();
                outcome = OUTCOME_SUCCESS;
                return answer;
            } catch (RestClientResponseException ex) {
                outcome = OUTCOME_HTTP_ERROR;
                throw new AskCompanionUnavailableException();
            } catch (RestClientException ex) {
                outcome = hasSocketTimeout(ex) ? OUTCOME_TIMEOUT : OUTCOME_HTTP_ERROR;
                throw new AskCompanionUnavailableException();
            } catch (IOException ex) {
                throw new AskCompanionUnavailableException();
            } finally {
                JsonNode usage = responseJson == null ? null : responseJson.path("usage");
                log.info(LLM_CALL_LOG_FORMAT, SCHEMA_NAME, LlmRoute.CRITIQUE,
                        model, LlmModelRouter.TIER_NOT_APPLICABLE,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt), 1, outcome,
                        usage == null ? null : LlmResponseUtils.asNullableInt(usage.get("input_tokens")),
                        usage == null ? null : LlmResponseUtils.asNullableInt(usage.get("output_tokens")),
                        usage == null ? null : LlmResponseUtils.asNullableInt(
                                usage.path("input_tokens_details").get("cached_tokens")),
                        usage == null ? null : LlmResponseUtils.asNullableInt(
                                usage.path("output_tokens_details").get("reasoning_tokens")));
            }
        } catch (IOException ex) {
            throw new AskCompanionUnavailableException();
        }
    }

    private static boolean hasSocketTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private ObjectNode buildRequest(
            CompanionContent companion,
            List<AskCompanionTurn> turnHistory,
            String question
    ) throws IOException {
        String model = properties.getSettings().getModelCritique();
        if (model == null || model.isBlank()
                || properties.getLlm().getApi().getApiKey() == null
                || properties.getLlm().getApi().getApiKey().isBlank()) {
            throw new AskCompanionUnavailableException();
        }
        ArrayNode input = objectMapper.createArrayNode();
        input.add(buildMessage("system", promptResources.askCompanionSystemPrompt()));
        input.add(buildMessage(
                "developer",
                promptResources.askCompanionDeveloperPromptTemplate()
                        .replace(COMPANION_PLACEHOLDER, objectMapper.writeValueAsString(companion))
        ));
        if (turnHistory != null) {
            for (AskCompanionTurn turn : turnHistory) {
                input.add(buildMessage(ROLE_USER, turn.question()));
                input.add(buildMessage(ROLE_ASSISTANT, turn.answer()));
            }
        }
        input.add(buildMessage(ROLE_USER, question));

        ObjectNode request = objectMapper.createObjectNode();
        request.put("model", model);
        request.set("input", input);
        ObjectNode format = request.putObject("text").putObject("format");
        format.put("type", "json_schema");
        format.put("name", SCHEMA_NAME);
        format.put("strict", true);
        format.set("schema", buildAnswerSchema());
        return request;
    }

    private ObjectNode buildMessage(String role, String text) {
        ObjectNode message = objectMapper.createObjectNode();
        message.put("role", role);
        ObjectNode content = message.putArray("content").addObject();
        content.put("type", ROLE_ASSISTANT.equals(role) ? "output_text" : "input_text");
        content.put("text", text);
        return message;
    }

    private ObjectNode buildAnswerSchema() {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        schema.putArray("required").add("answer");
        schema.putObject("properties").putObject("answer").put("type", "string");
        return schema;
    }

    private record PromptAnswer(String answer) {
    }
}
