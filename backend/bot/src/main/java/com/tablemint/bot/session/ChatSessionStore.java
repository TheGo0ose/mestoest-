package com.tablemint.bot.session;

import com.tablemint.bot.config.BotProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ChatSessionStore {

    private final Map<Long, ChatSession> sessions = new ConcurrentHashMap<>();
    private final String defaultLocale;

    public ChatSessionStore(BotProperties properties) {
        this.defaultLocale = properties.getDefaultLocale();
    }

    public ChatSession getOrCreate(long chatId) {
        return sessions.computeIfAbsent(chatId, id -> new ChatSession(defaultLocale));
    }
}
