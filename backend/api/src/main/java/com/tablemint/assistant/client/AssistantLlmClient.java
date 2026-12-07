package com.tablemint.assistant.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.assistant.config.AssistantProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class AssistantLlmClient {

    private static final Logger log = LoggerFactory.getLogger(AssistantLlmClient.class);
    private static final String VERTEX_EXPRESS_BASE_URL = "https://aiplatform.googleapis.com/v1/publishers/google";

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
        String apiKey = properties.getGeminiApiKey().trim();
        String baseUrl = properties.getGeminiBaseUrl().replaceAll("/$", "");
        String model = properties.getGeminiModel() != null ? properties.getGeminiModel().trim() : "gemini-2.5-flash";
        String modelPath = "/models/" + model + ":generateContent";
        String primaryUrl = baseUrl + modelPath;

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0.3);
        generationConfig.put("responseMimeType", "application/json");
        if (model.startsWith("gemini-4") || model.startsWith("gemini-3")) {
            generationConfig.put("thinkingConfig", Map.of("thinkingLevel", "low"));
        }

        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
                "generationConfig", generationConfig
        );

        try {
            String raw;
            try {
                raw = postGemini(primaryUrl, body, apiKey);
            } catch (RestClientResponseException ex) {
                int status = ex.getStatusCode().value();
                if ((status == 400 || status == 401 || status == 403)
                        && apiKey.startsWith("AQ.")
                        && baseUrl.contains("generativelanguage.googleapis.com")) {
                    String vertexUrl = VERTEX_EXPRESS_BASE_URL + modelPath;
                    try {
                        raw = postGemini(vertexUrl, body, apiKey);
                    } catch (RestClientResponseException vertexEx) {
                        log.warn("Gemini assistant call failed: status={} model={}",
                                vertexEx.getStatusCode().value(), properties.getGeminiModel());
                        return Optional.empty();
                    }
                } else {
                    log.warn("Gemini assistant call failed: status={} model={}", status, properties.getGeminiModel());
                    return Optional.empty();
                }
            }

            if (raw == null || raw.isBlank()) {
                log.warn("Gemini returned blank HTTP body: model={}", model);
                return Optional.empty();
            }
            JsonNode root = objectMapper.readTree(raw);
            String text = extractGeminiText(root);
            if (text == null || text.isBlank()) {
                String finishReason = root.path("candidates").path(0).path("finishReason").asText("UNKNOWN");
                log.warn("Gemini returned empty text parts: model={} finishReason={}", model, finishReason);
                return Optional.empty();
            }
            return parseStructuredJson("gemini", text);
        } catch (Exception ex) {
            log.warn("Gemini assistant call failed: type={} model={}",
                    ex.getClass().getSimpleName(), properties.getGeminiModel());
            return Optional.empty();
        }
    }

    private String postGemini(String url, Map<String, Object> body, String apiKey) {
        return restClient.post()
                .uri(url)
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
    }

    String extractGeminiText(JsonNode root) {
        JsonNode parts = root.path("candidates").path(0).path("content").path("parts");
        if (!parts.isArray()) {
            return null;
        }
        String lastFallbackText = null;
        for (JsonNode part : parts) {
            String text = part.path("text").asText("");
            if (text.isBlank()) {
                continue;
            }
            lastFallbackText = text;
            if (!part.path("thought").asBoolean(false)) {
                return text;
            }
        }
        return lastFallbackText;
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
            int firstBrace = cleaned.indexOf('{');
            int lastBrace = cleaned.lastIndexOf('}');
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                cleaned = cleaned.substring(firstBrace, lastBrace + 1);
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
                log.warn("LLM JSON response missing non-blank reply: provider={}", provider);
                return Optional.empty();
            }
            return Optional.of(new LlmRecommendation(provider, reply, ids));
        } catch (Exception ex) {
            log.warn("LLM structured JSON parse failed: provider={} type={}", provider, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
