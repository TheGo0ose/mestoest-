package com.tablemint.bot.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tablemint.bot.client.ApiDtos.CreateGuestBookingRequest;
import com.tablemint.bot.config.BotProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TableMintApiClientTest {

    private MockRestServiceServer server;
    private TableMintApiClient client;

    @BeforeEach
    void setUp() {
        BotProperties props = new BotProperties();
        props.setApiBaseUrl("http://localhost:8080/api/v1");
        props.setBotServiceToken("secret-bot-token");

        RestClient.Builder builder = RestClient.builder().baseUrl(props.getApiBaseUrl());
        server = MockRestServiceServer.bindTo(builder).build();

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        client = new TableMintApiClient(builder.build(), props, mapper);
    }

    @Test
    @DisplayName("Sends Bearer token, Accept-Language, and Idempotency-Key headers on guest booking")
    void sendsAuthLocaleAndIdempotencyHeaders() {
        UUID restId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        server.expect(requestTo("http://localhost:8080/api/v1/guest/bookings"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer secret-bot-token"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "ru"))
                .andExpect(header("Idempotency-Key", "idem-123"))
                .andRespond(withSuccess("""
                        {
                          "id": "20000000-0000-0000-0000-000000000002",
                          "reference": "TM-23456789",
                          "restaurantId": "10000000-0000-0000-0000-000000000001",
                          "tableId": "30000000-0000-0000-0000-000000000003",
                          "tableLabel": "A1",
                          "partySize": 2,
                          "startsAt": "2026-11-27T12:00:00Z",
                          "endsAt": "2026-11-27T13:30:00Z",
                          "status": "CONFIRMED",
                          "source": "TELEGRAM"
                        }
                        """, MediaType.APPLICATION_JSON));

        var res = client.createGuestBooking(
                new CreateGuestBookingRequest(restId, "2026-11-27T18:00:00+06:00", 2, "Айбек", "+996555123456", 42L, true, "1.0"),
                "idem-123",
                "ru"
        );

        assertEquals("TM-23456789", res.reference());
        server.verify();
    }

    @Test
    @DisplayName("Translates RFC 9457 ProblemDetail with fieldErrors into ApiProblemException")
    void translatesProblemDetailWithFieldErrors() {
        UUID restId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        server.expect(requestTo("http://localhost:8080/api/v1/guest/bookings"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("""
                                {
                                  "type": "https://tablemint.local/problems/validation-failed",
                                  "status": 400,
                                  "code": "VALIDATION_FAILED",
                                  "title": "Ошибка проверки данных",
                                  "detail": "Проверьте телефон",
                                  "fieldErrors": {
                                    "guestPhone": "Формат E.164"
                                  }
                                }
                                """));

        ApiProblemException ex = assertThrows(ApiProblemException.class, () ->
                client.createGuestBooking(
                        new CreateGuestBookingRequest(restId, "2026-11-27T18:00:00+06:00", 2, "Айбек", "bad", 42L, true, "1.0"),
                        "idem-bad",
                        "ru"
                )
        );

        assertEquals(400, ex.getStatus());
        assertEquals("VALIDATION_FAILED", ex.getCode());
        assertEquals("Формат E.164", ex.getFieldErrors().get("guestPhone"));
        server.verify();
    }
}
