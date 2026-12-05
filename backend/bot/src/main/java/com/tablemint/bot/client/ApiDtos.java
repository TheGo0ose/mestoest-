package com.tablemint.bot.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ApiDtos {

    private ApiDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProblemDetailDto(
            String type,
            Integer status,
            String code,
            String title,
            String detail,
            Map<String, String> fieldErrors
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OpeningHoursDto(
            int dayOfWeek,
            String opensAt,
            String closesAt
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RestaurantDetailDto(
            UUID id,
            String name,
            String city,
            String description,
            String about,
            String address,
            String phone,
            String timeZone,
            int sittingMinutes,
            int slotMinutes,
            List<OpeningHoursDto> openingHours
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RestaurantPageDto(
            List<RestaurantDetailDto> items,
            int page,
            int size,
            long totalItems
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PublicMenuItemDto(
            UUID id,
            String name,
            String description,
            String priceAmount,
            String currency
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PublicMenuSectionDto(
            UUID id,
            String name,
            List<PublicMenuItemDto> items
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PublicMenuDto(
            List<PublicMenuSectionDto> sections
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AvailabilityDto(
            LocalDate date,
            int partySize,
            List<String> slots
    ) {}

    public record CreateGuestBookingRequest(
            UUID restaurantId,
            String startsAt,
            int partySize,
            String guestName,
            String guestPhone,
            Long telegramUserId,
            boolean consentAccepted,
            String consentVersion
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BookingDto(
            UUID id,
            String reference,
            UUID restaurantId,
            UUID tableId,
            String tableLabel,
            int partySize,
            Instant startsAt,
            Instant endsAt,
            String status,
            String source
    ) {}

    public record CreateContactRequestBody(
            String name,
            String phone,
            String email,
            String message,
            Long telegramUserId,
            boolean consentAccepted,
            String consentVersion
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContactRequestDto(
            UUID id,
            UUID restaurantId,
            String status,
            Instant createdAt
    ) {}

    public record AssistantChatRequest(
            String message,
            String date,
            Integer partySize,
            String locale,
            Long telegramUserId
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AssistantRecommendationDto(
            UUID restaurantId,
            String name,
            String city,
            String address,
            String phone,
            String tablesSummary,
            String reason,
            List<String> availableSlots,
            String restaurantUrl,
            String bookingUrl
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AssistantChatResponse(
            String reply,
            String provider,
            List<AssistantRecommendationDto> recommendations
    ) {}
}
