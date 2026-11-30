package com.tablemint.bot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class TableMintBotI18nTest {

    @Test
    @DisplayName("Russian and English message bundles must contain identical keys")
    void shouldHaveIdenticalI18nKeys() throws Exception {
        Properties ru = loadProperties("/messages_ru.properties");
        Properties en = loadProperties("/messages_en.properties");

        assertFalse(ru.isEmpty(), "messages_ru.properties should not be empty");
        assertEquals(ru.stringPropertyNames(), en.stringPropertyNames(),
                "Keys in messages_ru.properties and messages_en.properties must match 1-to-1");
    }

    private Properties loadProperties(String resourcePath) throws Exception {
        Properties props = new Properties();
        try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
            assertNotNull(is, "Missing resource: " + resourcePath);
            props.load(new InputStreamReader(is, StandardCharsets.UTF_8));
        }
        return props;
    }
}
