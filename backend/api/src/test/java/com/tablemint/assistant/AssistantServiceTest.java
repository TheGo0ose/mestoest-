package com.tablemint.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.assistant.client.AssistantLlmClient;
import com.tablemint.assistant.client.AssistantLlmClient.LlmRecommendation;
import com.tablemint.assistant.config.AssistantProperties;
import com.tablemint.assistant.service.AssistantService;
import com.tablemint.assistant.service.AssistantService.AssistantChatResponse;
import com.tablemint.booking.model.Booking;
import com.tablemint.booking.model.BookingStatus;
import com.tablemint.booking.repository.BookingRepository;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.ratelimit.RateLimitService;
import com.tablemint.restaurant.model.DiningTable;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.repository.DiningTableRepository;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.restaurant.service.AvailabilityService;
import com.tablemint.restaurant.service.AvailabilityService.AvailabilityResponse;
import com.tablemint.restaurant.service.RestaurantCatalogService;
import com.tablemint.restaurant.service.RestaurantCatalogService.OpeningHoursDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuItemDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuSectionDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.RestaurantDetailDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.RestaurantPageDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssistantServiceTest {

    @Mock private RestaurantCatalogService catalogService;
    @Mock private AvailabilityService availabilityService;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private DiningTableRepository diningTableRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private AssistantLlmClient llmClient;

    private AssistantService assistantService;
    private UUID steakId;
    private UUID veganId;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
        RateLimitService rateLimitService = new RateLimitService(clock);
        assistantService = new AssistantService(
                catalogService,
                availabilityService,
                restaurantRepository,
                diningTableRepository,
                bookingRepository,
                llmClient,
                rateLimitService,
                new ObjectMapper(),
                clock,
                "http://localhost:3000",
                "Asia/Bishkek"
        );

        steakId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        veganId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaac");
    }

    @Test
    @DisplayName("AssistantService injects tables, busy intervals, hours, menu, and slots into LLM context and ranks matching venue")
    void scansTablesOccupancyMenuDescriptionAndAvailability() {
        List<OpeningHoursDto> hours = List.of(new OpeningHoursDto(5, "10:00:00", "23:00:00"));
        RestaurantDetailDto steakRest = new RestaurantDetailDto(
                steakId, "Мята и свет", "Бишкек", "Современная кухня", "Стейки и рыба",
                "ул. Токтогула, 120", "+996312123456", null, "Asia/Bishkek", 120, 30, hours, hours
        );
        RestaurantDetailDto veganRest = new RestaurantDetailDto(
                veganId, "Зелёный уголок", "Бишкек", "Вегетарианская кухня", "Сезонные салаты",
                "пр. Чуй, 100", "+996312000103", null, "Asia/Bishkek", 120, 30, hours, hours
        );

        Restaurant entitySteak = new Restaurant();
        entitySteak.setId(steakId);
        entitySteak.setMinLeadMinutes(60);
        entitySteak.setMaxAdvanceDays(60);

        DiningTable t1 = new DiningTable();
        t1.setId(UUID.randomUUID());
        t1.setRestaurantId(steakId);
        t1.setLabel("Столик 1");
        t1.setSeats(4);
        t1.setActive(true);

        DiningTable t2 = new DiningTable();
        t2.setId(UUID.randomUUID());
        t2.setRestaurantId(veganId);
        t2.setLabel("Столик VIP");
        t2.setSeats(6);
        t2.setActive(true);

        Booking existingBooking = new Booking();
        existingBooking.setTableId(t1.getId());
        existingBooking.setRestaurantId(steakId);
        existingBooking.setStatus(BookingStatus.CONFIRMED);
        existingBooking.setStartsAt(Instant.parse("2026-12-05T13:00:00Z"));
        existingBooking.setEndsAt(Instant.parse("2026-12-05T15:00:00Z"));

        when(catalogService.listRestaurants(null, 0, 50))
                .thenReturn(new RestaurantPageDto(List.of(steakRest, veganRest), 0, 50, 2));
        when(restaurantRepository.findAllById(any())).thenReturn(List.of(entitySteak));
        when(diningTableRepository.findByRestaurantIdAndActiveTrueOrderBySeatsAscLabelAsc(steakId))
                .thenReturn(List.of(t1));
        when(diningTableRepository.findByRestaurantIdAndActiveTrueOrderBySeatsAscLabelAsc(veganId))
                .thenReturn(List.of(t2));
        when(bookingRepository.findByRestaurantIdAndStartsAtBetweenOrderByStartsAtAsc(eq(steakId), any(), any()))
                .thenReturn(List.of(existingBooking));
        when(bookingRepository.findByRestaurantIdAndStartsAtBetweenOrderByStartsAtAsc(eq(veganId), any(), any()))
                .thenReturn(List.of());

        when(catalogService.getMenu(steakId)).thenReturn(new PublicMenuDto(List.of(
                new PublicMenuSectionDto(UUID.randomUUID(), "Горячее", List.of(
                        new PublicMenuItemDto(UUID.randomUUID(), "Фирменный стейк", "Рибай", "1450.00", "1450.00", "KGS", true)
                ))
        )));
        when(catalogService.getMenu(veganId)).thenReturn(new PublicMenuDto(List.of(
                new PublicMenuSectionDto(UUID.randomUUID(), "Салаты", List.of(
                        new PublicMenuItemDto(UUID.randomUUID(), "Салат с печёной свёклой", "Руккола и сыр", "390.00", "390.00", "KGS", true)
                ))
        )));

        LocalDate tomorrow = LocalDate.of(2026, 12, 5);
        when(availabilityService.getAvailability(steakId, tomorrow, 4))
                .thenReturn(new AvailabilityResponse(tomorrow, 4, List.of("2026-12-05T17:00:00+06:00")));
        when(availabilityService.getAvailability(veganId, tomorrow, 4))
                .thenReturn(new AvailabilityResponse(tomorrow, 4, List.of("2026-12-05T18:30:00+06:00")));
        when(llmClient.generateRecommendation(anyString(), anyString())).thenReturn(Optional.empty());

        // Notice natural language extraction: "завтра" -> 2026-12-05, "на 4 гостей" -> partySize 4
        AssistantChatResponse res = assistantService.chat(
                "Хочу вегетарианский салат со свёклой завтра на 4 гостей",
                null,
                null,
                "ru",
                "IP:127.0.0.1"
        );

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).generateRecommendation(anyString(), promptCaptor.capture());
        String sentPrompt = promptCaptor.getValue();
        assertTrue(sentPrompt.contains("Столик VIP"));
        assertTrue(sentPrompt.contains("19:00-21:00")); // 13:00Z-15:00Z in Asia/Bishkek (+06:00)

        assertEquals("stub", res.provider());
        assertEquals(veganId, res.recommendations().get(0).restaurantId());
        assertTrue(res.recommendations().get(0).tablesSummary().contains("Столик VIP"));
        assertEquals("http://localhost:3000/ru/restaurants/" + veganId + "/book?date=2026-12-05&guests=4",
                res.recommendations().get(0).bookingUrl());
    }

    @Test
    @DisplayName("AssistantService filters hallucinated UUIDs from Gemini response and strips <...> around keys")
    void geminiResponseFiltersHallucinatedIdsAndStripsBrackets() {
        RestaurantDetailDto steakRest = new RestaurantDetailDto(
                steakId, "Мята и свет", "Бишкек", "Современная кухня", "Стейки",
                "ул. Токтогула, 120", "+996312123456", null, "Asia/Bishkek", 120, 30, List.of(), List.of()
        );
        when(catalogService.listRestaurants(null, 0, 50))
                .thenReturn(new RestaurantPageDto(List.of(steakRest), 0, 50, 1));
        when(restaurantRepository.findAllById(any())).thenReturn(List.of());
        when(diningTableRepository.findByRestaurantIdAndActiveTrueOrderBySeatsAscLabelAsc(steakId)).thenReturn(List.of());
        when(bookingRepository.findByRestaurantIdAndStartsAtBetweenOrderByStartsAtAsc(eq(steakId), any(), any())).thenReturn(List.of());
        when(catalogService.getMenu(steakId)).thenReturn(new PublicMenuDto(List.of()));
        when(availabilityService.getAvailability(eq(steakId), any(), eq(2)))
                .thenReturn(new AvailabilityResponse(LocalDate.of(2026, 12, 4), 2, List.of("2026-12-04T19:00:00+06:00")));
        when(llmClient.generateRecommendation(anyString(), anyString()))
                .thenReturn(Optional.of(new LlmRecommendation(
                        "gemini",
                        "Try Мята и свет!",
                        List.of(steakId.toString(), "not-a-uuid", UUID.randomUUID().toString())
                )));

        AssistantChatResponse res = assistantService.chat("Steak for two today", null, null, "en", "IP:127.0.0.2");
        assertEquals("gemini", res.provider());
        assertEquals(1, res.recommendations().size());
        assertEquals(steakId, res.recommendations().get(0).restaurantId());

        AssistantProperties props = new AssistantProperties();
        assertFalse(props.hasConfiguredGeminiKey());
        props.setGeminiApiKey("your_gemini_api_key_here");
        assertFalse(props.hasConfiguredGeminiKey());
        props.setGeminiApiKey("<AIzaSyRealExampleKey12345>");
        assertTrue(props.hasConfiguredGeminiKey());
        assertEquals("AIzaSyRealExampleKey12345", props.getGeminiApiKey());
    }

    @Test
    @DisplayName("AssistantService rejects blank message")
    void rejectsBlankMessage() {
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                assistantService.chat("  ", null, null, "ru", "IP:127.0.0.3")).getErrorCode());
    }
}
