package com.tablemint.common;

import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.idempotency.IdempotencyRecord;
import com.tablemint.common.idempotency.IdempotencyRepository;
import com.tablemint.common.idempotency.IdempotencyService;
import com.tablemint.common.ratelimit.RateLimitService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommonServicesAndI18nTest {

    @Mock private IdempotencyRepository idempotencyRepository;

    @Test
    @DisplayName("IdempotencyService hashes payloads, locks rows, detects mismatches, saves responses, and cleans up >24h records")
    void idempotencyServiceAllBranches() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-26T12:00:00Z"), ZoneOffset.UTC);
        IdempotencyService service = new IdempotencyService(idempotencyRepository, clock);

        String h1 = IdempotencyService.computeHash("payload-1");
        assertEquals(64, h1.length());
        assertEquals(h1, IdempotencyService.computeHash("payload-1"));

        // Placeholder row without responseBody returns empty so caller proceeds
        IdempotencyRecord placeholder = new IdempotencyRecord("SCOPE", "k1", h1, 0, null, Instant.now(clock));
        when(idempotencyRepository.findByScopeAndIdemKeyForUpdate("SCOPE", "k1")).thenReturn(Optional.of(placeholder));
        assertTrue(service.lockAndCheck("SCOPE", "k1", h1).isEmpty());

        // Completed row with matching hash returns cached record
        IdempotencyRecord completed = new IdempotencyRecord("SCOPE", "k2", h1, 201, "{\"ok\":true}", Instant.now(clock));
        when(idempotencyRepository.findByScopeAndIdemKeyForUpdate("SCOPE", "k2")).thenReturn(Optional.of(completed));
        assertTrue(service.lockAndCheck("SCOPE", "k2", h1).isPresent());

        // Mismatched hash throws IDEMPOTENCY_KEY_MISMATCH
        assertEquals(ErrorCode.IDEMPOTENCY_KEY_MISMATCH, assertThrows(DomainException.class, () ->
                service.lockAndCheck("SCOPE", "k2", "different-hash")).getErrorCode());

        // saveRecord updates existing or inserts new
        when(idempotencyRepository.findByScopeAndIdemKey("SCOPE", "k1")).thenReturn(Optional.of(placeholder));
        when(idempotencyRepository.save(any(IdempotencyRecord.class))).thenAnswer(inv -> inv.getArgument(0));
        IdempotencyRecord savedExisting = service.saveRecord("SCOPE", "k1", h1, 201, "{\"id\":1}");
        assertEquals(201, savedExisting.getResponseStatus());
        assertEquals("{\"id\":1}", savedExisting.getResponseBody());

        when(idempotencyRepository.findByScopeAndIdemKey("SCOPE", "k3")).thenReturn(Optional.empty());
        IdempotencyRecord savedNew = service.saveRecord("SCOPE", "k3", h1, 200, "{\"id\":2}");
        assertEquals("k3", savedNew.getIdemKey());

        service.cleanupExpiredRecords();
        verify(idempotencyRepository).deleteOlderThan(eq(Instant.parse("2026-11-25T12:00:00Z")));
    }

    @Test
    @DisplayName("RateLimitService enforces contact 5/hour and login 5/min limits")
    void rateLimitServiceAllBranches() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-26T12:00:00Z"), ZoneOffset.UTC);
        RateLimitService rl = new RateLimitService(clock);

        for (int i = 0; i < 5; i++) {
            rl.checkContactRateLimit("TG:123");
            rl.checkLoginRateLimit("1.2.3.4");
        }
        assertEquals(ErrorCode.RATE_LIMITED, assertThrows(DomainException.class,
                () -> rl.checkContactRateLimit("TG:123")).getErrorCode());
        assertEquals(ErrorCode.RATE_LIMITED, assertThrows(DomainException.class,
                () -> rl.checkLoginRateLimit("1.2.3.4")).getErrorCode());

        rl.clearAll();
        assertDoesNotThrow(() -> rl.checkContactRateLimit("TG:123"));
    }

    @Test
    @DisplayName("B15 / 1.11: Every ErrorCode has non-blank translations in both messages_ru.properties and messages_en.properties")
    void everyErrorCodeHasRuAndEnMessagesWithExactParity() throws Exception {
        Properties ru = loadProps("/messages_ru.properties");
        Properties en = loadProps("/messages_en.properties");

        assertEquals(ru.stringPropertyNames(), en.stringPropertyNames(),
                "messages_ru.properties and messages_en.properties must contain identical key sets");

        for (ErrorCode code : ErrorCode.values()) {
            String key = code.name() + ".title";
            assertNotNull(ru.getProperty(key), "Missing RU key: " + key);
            assertFalse(ru.getProperty(key).isBlank(), "Blank RU value for: " + key);
            assertNotNull(en.getProperty(key), "Missing EN key: " + key);
            assertFalse(en.getProperty(key).isBlank(), "Blank EN value for: " + key);
        }
    }

    private Properties loadProps(String path) throws Exception {
        Properties p = new Properties();
        try (InputStream is = getClass().getResourceAsStream(path)) {
            assertNotNull(is, "Missing resource: " + path);
            p.load(new InputStreamReader(is, StandardCharsets.UTF_8));
        }
        return p;
    }
}
