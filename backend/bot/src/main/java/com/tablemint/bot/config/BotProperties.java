package com.tablemint.bot.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class BotProperties {

    private String apiBaseUrl = "http://localhost:8080/api/v1";
    private String botServiceToken = "";
    private String defaultLocale = "ru";
    private String timezone = "Asia/Bishkek";
    private Telegram telegram = new Telegram();

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String getBotServiceToken() {
        return botServiceToken;
    }

    public void setBotServiceToken(String botServiceToken) {
        this.botServiceToken = botServiceToken;
    }

    public String getDefaultLocale() {
        return defaultLocale;
    }

    public void setDefaultLocale(String defaultLocale) {
        this.defaultLocale = defaultLocale;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public Telegram getTelegram() {
        return telegram;
    }

    public void setTelegram(Telegram telegram) {
        this.telegram = telegram;
    }

    public static class Telegram {
        private boolean enabled = true;
        private String token = "";
        private String username = "tablemint_bot";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getToken() {
            if (token == null) return "";
            String t = token.trim();
            if (t.length() >= 2 && t.startsWith("<") && t.endsWith(">")) {
                return t.substring(1, t.length() - 1).trim();
            }
            return t;
        }

        public void setToken(String token) {
            if (token != null && token.trim().length() >= 2 && token.trim().startsWith("<") && token.trim().endsWith(">")) {
                String t = token.trim();
                this.token = t.substring(1, t.length() - 1).trim();
            } else {
                this.token = token;
            }
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        @Override
        public String toString() {
            return "Telegram{enabled=" + enabled + ", username='" + username + "', token='[REDACTED]'}";
        }
    }

    @Override
    public String toString() {
        return "BotProperties{apiBaseUrl='" + apiBaseUrl + "', defaultLocale='" + defaultLocale
                + "', timezone='" + timezone + "', telegram=" + telegram + "}";
    }
}
