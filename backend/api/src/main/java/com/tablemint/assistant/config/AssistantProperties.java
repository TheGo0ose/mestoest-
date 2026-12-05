package com.tablemint.assistant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.assistant")
public class AssistantProperties {

    private String provider = "gemini";
    private String geminiApiKey = "";
    private String geminiModel = "gemini-2.5-flash";
    private String geminiBaseUrl = "https://generativelanguage.googleapis.com/v1beta";
    private String localBaseUrl = "http://localhost:11434/v1/chat/completions";
    private String localModel = "tablemint-ai";

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getGeminiApiKey() {
        return stripAngleBrackets(geminiApiKey);
    }

    public void setGeminiApiKey(String geminiApiKey) {
        this.geminiApiKey = stripAngleBrackets(geminiApiKey);
    }

    public String getGeminiModel() {
        return geminiModel;
    }

    public void setGeminiModel(String geminiModel) {
        this.geminiModel = geminiModel;
    }

    public String getGeminiBaseUrl() {
        return geminiBaseUrl;
    }

    public void setGeminiBaseUrl(String geminiBaseUrl) {
        this.geminiBaseUrl = geminiBaseUrl;
    }

    public String getLocalBaseUrl() {
        return localBaseUrl;
    }

    public void setLocalBaseUrl(String localBaseUrl) {
        this.localBaseUrl = localBaseUrl;
    }

    public String getLocalModel() {
        return localModel;
    }

    public void setLocalModel(String localModel) {
        this.localModel = localModel;
    }

    private static String stripAngleBrackets(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("<") && trimmed.endsWith(">")) {
            return trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    public boolean hasConfiguredGeminiKey() {
        String cleaned = getGeminiApiKey();
        if (cleaned.isBlank()) {
            return false;
        }
        String lower = cleaned.toLowerCase();
        return !lower.startsWith("your_")
                && !lower.contains("gemini_api_key")
                && !lower.equals("key")
                && !lower.equals("changeme");
    }
}
