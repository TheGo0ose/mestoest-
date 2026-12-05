package com.tablemint.assistant.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.assistant.config.AssistantProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class AssistantLlmClient {

    private static final Logger log = LoggerFactory.getLogger(AssistantLlmClient.class);

    public record LlmRecommendation(String provider, String reply, List<String> recommendedIds) {}

    private final AssistantProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public AssistantLlmClient(AssistantProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.builder().build();
    }

    public Optional<LlmRecommendation> generateRecommendation(String systemPrompt, String userPrompt) {
        String provider = properties.getProvider() != null ? properties.getProvider().trim().toLowerCase() : "stub";
        if ("gemini".equals(provider)) {
            if (!properties.hasConfiguredGeminiKey()) {
                return Optional.empty();
            }
            return callGemini(systemPrompt, userPrompt);
        }
        if ("local".equals(provider)) {
            return callLocalOpenAiCompatible(systemPrompt, userPrompt);
        }
        return Optional.empty();
    }

    private Optional<LlmRecommendation> callGemini(String systemPrompt, String userPrompt) {
        try {
            String url = properties.getGeminiBaseUrl().replaceAll("/$", "")
                    + "/models/" + properties.getGeminiModel() + ":generateContent";

            Map<String, Object> body = Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
                    "generationConfig", Map.of(
                            "temperature", 0.3,
                            "responseMimeType", "application/json"
                    )
            );

            String raw = restClient.post()
                    .uri(url)
                    .header("x-goog-api-key", properties.getGeminiApiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            JsonNode root = objectMapper.readTree(raw);
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || textNode.asText().isBlank()) {
                return Optional.empty();
            }
            return parseStructuredJson("gemini", textNode.asText());
        } catch (Exception ex) {
            log.warn("Gemini assistant call failed: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private Optional<LlmRecommendation> callLocalOpenAiCompatible(String systemPrompt, String userPrompt) {
        try {
            Map<String, Object> body = Map.of(
                    "model", properties.getLocalModel(),
                    "temperature", 0.25,
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );

            String raw = restClient.post()
                    .uri(properties.getLocalBaseUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            JsonNode root = objectMapper.readTree(raw);
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || contentNode.asText().isBlank()) {
                return Optional.empty();
            }
            return parseStructuredJson("local", contentNode.asText());
        } catch (Exception ex) {
            log.warn("Local LLM assistant call failed: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    Optional<LlmRecommendation> parseStructuredJson(String provider, String rawJson) {
        try {
            String cleaned = rawJson.trim();
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
            }
            JsonNode node = objectMapper.readTree(cleaned);
            String reply = node.path("reply").asText("").trim();
            List<String> ids = new ArrayList<>();
            JsonNode idsNode = node.path("recommendedIds");
            if (idsNode.isArray()) {
                for (JsonNode idEl : idsNode) {
                    String val = idEl.asText("").trim();
                    if (!val.isBlank()) {
                        ids.add(val);
                    }
                }
            }
            if (reply.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new LlmRecommendation(provider, reply, ids));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }
}
