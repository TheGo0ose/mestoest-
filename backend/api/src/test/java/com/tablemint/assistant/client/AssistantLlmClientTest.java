package com.tablemint.assistant.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.assistant.client.AssistantLlmClient.LlmRecommendation;
import com.tablemint.assistant.config.AssistantProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class AssistantLlmClientTest {

    private ObjectMapper objectMapper;
    private AssistantLlmClient client;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        client = new AssistantLlmClient(new AssistantProperties(), objectMapper);
    }

    @Test
    @DisplayName("extractGeminiText skips thinking parts and returns JSON answer part")
    void extractGeminiTextSkipsThinkingParts() throws Exception {
        String payload = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {"thought": true, "text": "Internal reasoning before JSON"},
                          {"text": "{\\"reply\\":\\"Советую Мята и свет\\",\\"recommendedIds\\":[\\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\\"]}"}
                        ]
                      }
                    }
                  ]
                }
                """;
        JsonNode root = objectMapper.readTree(payload);
        String extracted = client.extractGeminiText(root);
        assertNotNull(extracted);
        assertFalse(extracted.contains("Internal reasoning"));

        Optional<LlmRecommendation> rec = client.parseStructuredJson("gemini", extracted);
        assertTrue(rec.isPresent());
        assertEquals("gemini", rec.get().provider());
        assertEquals("Советую Мята и свет", rec.get().reply());
        assertEquals(List.of("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"), rec.get().recommendedIds());
    }

    @Test
    @DisplayName("parseStructuredJson strips markdown json fences")
    void parseStructuredJsonStripsFences() {
        String fenced = """
                ```json
                {"reply": "Try Arzu", "recommendedIds": ["id-1", " "]}
                ```
                """;
        Optional<LlmRecommendation> rec = client.parseStructuredJson("gemini", fenced);
        assertTrue(rec.isPresent());
        assertEquals("Try Arzu", rec.get().reply());
        assertEquals(List.of("id-1"), rec.get().recommendedIds());
    }
}
