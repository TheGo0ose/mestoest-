package com.tablemint.bot.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.bot.client.ApiDtos.*;
import com.tablemint.bot.config.BotProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Component
public class TableMintApiClient {

    private final RestClient restClient;
    private final BotProperties properties;
    private final ObjectMapper objectMapper;

    public TableMintApiClient(RestClient apiRestClient, BotProperties properties, ObjectMapper objectMapper) {
        this.restClient = apiRestClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public List<RestaurantDetailDto> listRestaurants(String locale) {
        try {
            RestaurantPageDto page = restClient.get()
                    .uri("/restaurants?page=0&size=50")
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .retrieve()
                    .body(RestaurantPageDto.class);
            return page != null && page.items() != null ? page.items() : Collections.emptyList();
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public RestaurantDetailDto getRestaurant(UUID restaurantId, String locale) {
        try {
            return restClient.get()
                    .uri("/restaurants/{id}", restaurantId)
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .retrieve()
                    .body(RestaurantDetailDto.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public PublicMenuDto getMenu(UUID restaurantId, String locale) {
        try {
            return restClient.get()
                    .uri("/restaurants/{id}/menu", restaurantId)
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .retrieve()
                    .body(PublicMenuDto.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public AvailabilityDto getAvailability(UUID restaurantId, LocalDate date, int partySize, String locale) {
        try {
            return restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/restaurants/{id}/availability")
                            .queryParam("date", date.toString())
                            .queryParam("partySize", partySize)
                            .build(restaurantId))
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .retrieve()
                    .body(AvailabilityDto.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public BookingDto createGuestBooking(CreateGuestBookingRequest req, String idempotencyKey, String locale) {
        try {
            return restClient.post()
                    .uri("/guest/bookings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .header("Idempotency-Key", idempotencyKey)
                    .headers(this::addBotAuthIfPresent)
                    .body(req)
                    .retrieve()
                    .body(BookingDto.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public ContactRequestDto createContactRequest(UUID restaurantId, CreateContactRequestBody req, String locale) {
        try {
            return restClient.post()
                    .uri("/restaurants/{id}/contact-requests", restaurantId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .body(req)
                    .retrieve()
                    .body(ContactRequestDto.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    public AssistantChatResponse chatWithAssistant(AssistantChatRequest req, String locale) {
        try {
            return restClient.post()
                    .uri("/assistant/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.ACCEPT_LANGUAGE, normalizeLocale(locale))
                    .headers(this::addBotAuthIfPresent)
                    .body(req)
                    .retrieve()
                    .body(AssistantChatResponse.class);
        } catch (RestClientResponseException ex) {
            throw translateProblem(ex);
        }
    }

    private void addBotAuthIfPresent(HttpHeaders headers) {
        String token = properties.getBotServiceToken();
        if (token != null && !token.isBlank()) {
            headers.setBearerAuth(token.trim());
        }
    }

    private String normalizeLocale(String locale) {
        return "en".equalsIgnoreCase(locale) ? "en" : "ru";
    }

    private ApiProblemException translateProblem(RestClientResponseException ex) {
        try {
            String raw = ex.getResponseBodyAsString();
            if (!raw.isBlank()) {
                ProblemDetailDto problem = objectMapper.readValue(raw, ProblemDetailDto.class);
                if (problem.title() != null && !problem.title().isBlank()) {
                    String title = problem.detail() != null && !problem.detail().isBlank()
                            && "VALIDATION_FAILED".equals(problem.code())
                            ? problem.title() + ": " + problem.detail()
                            : problem.title();
                    return new ApiProblemException(
                            ex.getStatusCode().value(),
                            problem.code() != null ? problem.code() : "API_ERROR",
                            title,
                            problem.fieldErrors()
                    );
                }
            }
        } catch (Exception ignored) {
        }
        return new ApiProblemException(ex.getStatusCode().value(), "API_ERROR", ex.getStatusText());
    }
}
