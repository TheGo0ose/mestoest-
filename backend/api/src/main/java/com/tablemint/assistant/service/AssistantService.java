package com.tablemint.assistant.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.assistant.client.AssistantLlmClient;
import com.tablemint.assistant.client.AssistantLlmClient.LlmRecommendation;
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
import com.tablemint.restaurant.service.RestaurantCatalogService;
import com.tablemint.restaurant.service.RestaurantCatalogService.OpeningHoursDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuItemDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuSectionDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.RestaurantDetailDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_RECOMMENDATIONS = 3;

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b");
    private static final Pattern PARTY_NUMBER_PATTERN = Pattern.compile(
            "(?:на\\s+(\\d{1,2})\\b|(\\d{1,2})\\s*(?:чел|гост|персон|мест|people|guests|person))",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private final RestaurantCatalogService catalogService;
    private final AvailabilityService availabilityService;
    private final RestaurantRepository restaurantRepository;
    private final DiningTableRepository diningTableRepository;
    private final BookingRepository bookingRepository;
    private final AssistantLlmClient llmClient;
    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String webBaseUrl;
    private final String defaultTimezone;

    public AssistantService(
            RestaurantCatalogService catalogService,
            AvailabilityService availabilityService,
            RestaurantRepository restaurantRepository,
            DiningTableRepository diningTableRepository,
            BookingRepository bookingRepository,
            AssistantLlmClient llmClient,
            RateLimitService rateLimitService,
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${app.web-base-url:http://localhost:3000}") String webBaseUrl,
            @Value("${app.timezone:Asia/Bishkek}") String defaultTimezone
    ) {
        this.catalogService = catalogService;
        this.availabilityService = availabilityService;
        this.restaurantRepository = restaurantRepository;
        this.diningTableRepository = diningTableRepository;
        this.bookingRepository = bookingRepository;
        this.llmClient = llmClient;
        this.rateLimitService = rateLimitService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.webBaseUrl = webBaseUrl != null ? webBaseUrl.replaceAll("/$", "") : "http://localhost:3000";
        this.defaultTimezone = defaultTimezone;
    }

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

    public record AssistantChatResponse(
            String reply,
            String provider,
            List<AssistantRecommendationDto> recommendations
    ) {}

    private record TableStatusInfo(
            String label,
            int seats,
            List<String> busyIntervals
    ) {}

    private record VenueSnapshot(
            RestaurantDetailDto detail,
            int minLeadMinutes,
            int maxAdvanceDays,
            List<String> hoursFormatted,
            int totalActiveTables,
            int maxTableSeats,
            int totalSeatsCapacity,
            List<TableStatusInfo> tables,
            String tablesSummary,
            List<Map<String, Object>> menuSections,
            List<String> menuHighlights,
            String searchableText,
            List<String> freeSlotsFormatted
    ) {}

    @Transactional(readOnly = true)
    public AssistantChatResponse chat(
            String userMessage,
            LocalDate requestedDate,
            Integer requestedPartySize,
            String locale,
            String clientKey
    ) {
        rateLimitService.checkAssistantRateLimit(clientKey);

        if (userMessage == null || userMessage.isBlank()) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED);
        }

        String normalizedLocale = "en".equalsIgnoreCase(locale) ? "en" : "ru";
        ZoneId zone = ZoneId.of(defaultTimezone);
        ZonedDateTime nowZoned = Instant.now(clock).atZone(zone);

        LocalDate targetDate = requestedDate != null
                ? requestedDate
                : extractDateFromText(userMessage, nowZoned);
        int targetPartySize = (requestedPartySize != null && requestedPartySize >= 1)
                ? requestedPartySize
                : extractPartySizeFromText(userMessage);

        List<RestaurantDetailDto> published = catalogService.listRestaurants(null, 0, 50).items();
        if (published.isEmpty()) {
            String emptyReply = "en".equals(normalizedLocale)
                    ? "There are no published restaurants available right now. Please check back later."
                    : "Сейчас в каталоге нет опубликованных ресторанов. Попробуйте заглянуть позже.";
            return new AssistantChatResponse(emptyReply, "stub", List.of());
        }

        Map<UUID, Restaurant> rawRestaurants = restaurantRepository.findAllById(
                published.stream().map(RestaurantDetailDto::id).toList()
        ).stream().collect(Collectors.toMap(Restaurant::getId, r -> r));

        List<VenueSnapshot> snapshots = new ArrayList<>();
        Map<UUID, VenueSnapshot> byId = new LinkedHashMap<>();
        for (RestaurantDetailDto r : published) {
            VenueSnapshot snap = buildVenueSnapshot(r, rawRestaurants.get(r.id()), targetDate, targetPartySize, normalizedLocale);
            snapshots.add(snap);
            byId.put(r.id(), snap);
        }

        String systemPrompt = buildSystemPrompt(normalizedLocale);
        String userPrompt = buildUserPrompt(snapshots, userMessage.trim(), targetDate, targetPartySize, normalizedLocale);

        Optional<LlmRecommendation> llmResult = llmClient.generateRecommendation(systemPrompt, userPrompt);
        if (llmResult.isPresent()) {
            LlmRecommendation rec = llmResult.get();
            List<AssistantRecommendationDto> verified = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (String rawId : rec.recommendedIds()) {
                try {
                    UUID id = UUID.fromString(rawId);
                    VenueSnapshot snap = byId.get(id);
                    if (snap != null && seen.add(id) && verified.size() < MAX_RECOMMENDATIONS) {
                        verified.add(toRecommendationDto(snap, targetDate, targetPartySize, normalizedLocale));
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
            log.info("Assistant chat served provider={} locale={} recommendedCount={}",
                    rec.provider(), normalizedLocale, verified.size());
            return new AssistantChatResponse(rec.reply(), rec.provider(), verified);
        }

        List<VenueSnapshot> ranked = rankVenuesDeterministically(snapshots, userMessage, targetPartySize);
        List<AssistantRecommendationDto> recs = ranked.stream()
                .limit(MAX_RECOMMENDATIONS)
                .map(s -> toRecommendationDto(s, targetDate, targetPartySize, normalizedLocale))
                .toList();

        String reply = buildStubReply(recs, targetDate, targetPartySize, normalizedLocale);
        log.info("Assistant chat served provider=stub locale={} recommendedCount={}", normalizedLocale, recs.size());
        return new AssistantChatResponse(reply, "stub", recs);
    }

    private VenueSnapshot buildVenueSnapshot(
            RestaurantDetailDto r,
            Restaurant entity,
            LocalDate date,
            int partySize,
            String locale
    ) {
        ZoneId zone = ZoneId.of(r.timeZone() != null && !r.timeZone().isBlank() ? r.timeZone() : defaultTimezone);
        int minLead = entity != null ? entity.getMinLeadMinutes() : 60;
        int maxAdvance = entity != null ? entity.getMaxAdvanceDays() : 60;

        StringBuilder search = new StringBuilder();
        search.append(safeLower(r.name())).append(' ')
                .append(safeLower(r.city())).append(' ')
                .append(safeLower(r.description())).append(' ')
                .append(safeLower(r.about())).append(' ')
                .append(safeLower(r.address())).append(' ');

        // 1. Opening hours
        List<String> hoursFormatted = new ArrayList<>();
        if (r.openingHours() != null) {
            for (OpeningHoursDto oh : r.openingHours()) {
                String opens = oh.opens() != null ? oh.opens() : oh.opensAt();
                String closes = oh.closes() != null ? oh.closes() : oh.closesAt();
                hoursFormatted.add("D" + oh.effectiveDay() + " " + opens + "-" + closes);
            }
        }

        // 2. Dining tables & live confirmed bookings on target date (zero PII: only time intervals)
        List<DiningTable> activeTables = diningTableRepository.findByRestaurantIdAndActiveTrueOrderBySeatsAscLabelAsc(r.id());
        Instant dayStart = date.atStartOfDay(zone).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
        List<Booking> dayBookings = bookingRepository.findByRestaurantIdAndStartsAtBetweenOrderByStartsAtAsc(
                r.id(), dayStart, dayEnd
        );
        Map<UUID, List<String>> busyByTable = new HashMap<>();
        for (Booking b : dayBookings) {
            if (b.getStatus() == BookingStatus.CONFIRMED && b.getTableId() != null) {
                String interval = b.getStartsAt().atZone(zone).format(HH_MM)
                        + "-" + b.getEndsAt().atZone(zone).format(HH_MM);
                busyByTable.computeIfAbsent(b.getTableId(), k -> new ArrayList<>()).add(interval);
            }
        }

        List<TableStatusInfo> tableInfos = new ArrayList<>();
        int maxSeats = 0;
        int totalCapacity = 0;
        for (DiningTable t : activeTables) {
            maxSeats = Math.max(maxSeats, t.getSeats());
            totalCapacity += t.getSeats();
            List<String> busy = busyByTable.getOrDefault(t.getId(), List.of());
            tableInfos.add(new TableStatusInfo(t.getLabel(), t.getSeats(), busy));
            search.append(safeLower(t.getLabel())).append(' ').append(t.getSeats()).append(" мест ");
        }

        String tablesSummary = buildTablesSummary(tableInfos, maxSeats, locale);

        // 3. Full public menu sections & dishes
        List<Map<String, Object>> menuSections = new ArrayList<>();
        List<String> highlights = new ArrayList<>();
        try {
            PublicMenuDto menu = catalogService.getMenu(r.id());
            if (menu != null && menu.sections() != null) {
                for (PublicMenuSectionDto sec : menu.sections()) {
                    search.append(safeLower(sec.name())).append(' ');
                    List<String> secItems = new ArrayList<>();
                    if (sec.items() != null) {
                        for (PublicMenuItemDto item : sec.items()) {
                            String dishLine = item.name() + " — " + item.priceAmount() + " " + item.currency()
                                    + (item.description() != null && !item.description().isBlank()
                                    ? " (" + item.description() + ")" : "");
                            secItems.add(dishLine);
                            highlights.add(item.name() + " (" + item.priceAmount() + " " + item.currency() + ")");
                            search.append(safeLower(item.name())).append(' ')
                                    .append(safeLower(item.description())).append(' ');
                        }
                    }
                    if (!secItems.isEmpty()) {
                        menuSections.add(Map.of("section", sec.name(), "items", secItems));
                    }
                }
            }
        } catch (DomainException ignored) {
        }

        // 4. Available booking time slots for targetDate & partySize
        List<String> formattedSlots = new ArrayList<>();
        try {
            var avail = availabilityService.getAvailability(r.id(), date, partySize);
            if (avail != null && avail.slots() != null) {
                for (String iso : avail.slots()) {
                    formattedSlots.add(formatSlotTime(iso));
                }
            }
        } catch (DomainException ignored) {
        }

        return new VenueSnapshot(
                r,
                minLead,
                maxAdvance,
                hoursFormatted,
                activeTables.size(),
                maxSeats,
                totalCapacity,
                tableInfos,
                tablesSummary,
                menuSections,
                highlights,
                search.toString(),
                formattedSlots
        );
    }

    private String buildTablesSummary(List<TableStatusInfo> tables, int maxSeats, String locale) {
        if (tables.isEmpty()) {
            return "en".equals(locale) ? "No active tables" : "Нет активных столиков";
        }
        String joined = tables.stream()
                .limit(6)
                .map(t -> t.label() + " (" + t.seats() + ("en".equals(locale) ? " seats)" : " м.)"))
                .collect(Collectors.joining(", "));
        if ("en".equals(locale)) {
            return tables.size() + " tables (up to " + maxSeats + " guests/table): " + joined;
        }
        return tables.size() + " стол. (до " + maxSeats + " гост. за столом): " + joined;
    }

    private List<VenueSnapshot> rankVenuesDeterministically(
            List<VenueSnapshot> snapshots,
            String userMessage,
            int partySize
    ) {
        List<String> tokens = Arrays.stream(userMessage.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+"))
                .filter(t -> t.length() >= 3)
                .toList();

        return snapshots.stream()
                .sorted((a, b) -> {
                    int scoreA = scoreVenue(a, tokens, partySize);
                    int scoreB = scoreVenue(b, tokens, partySize);
                    if (scoreA != scoreB) {
                        return Integer.compare(scoreB, scoreA);
                    }
                    return Integer.compare(b.freeSlotsFormatted().size(), a.freeSlotsFormatted().size());
                })
                .toList();
    }

    private int scoreVenue(VenueSnapshot snap, List<String> tokens, int partySize) {
        int score = snap.freeSlotsFormatted().isEmpty() ? 0 : 3;
        if (snap.maxTableSeats() >= partySize) {
            score += 2;
        }
        String text = snap.searchableText();
        for (String token : tokens) {
            String stem = token.length() > 5 ? token.substring(0, token.length() - 2) : token;
            if (text.contains(token)) {
                score += 4;
            } else if (stem.length() >= 4 && text.contains(stem)) {
                score += 2;
            }
        }
        return score;
    }

    private AssistantRecommendationDto toRecommendationDto(
            VenueSnapshot snap,
            LocalDate date,
            int partySize,
            String locale
    ) {
        RestaurantDetailDto r = snap.detail();
        String restaurantUrl = webBaseUrl + "/" + locale + "/restaurants/" + r.id();
        String bookingUrl = restaurantUrl + "/book?date=" + date + "&guests=" + partySize;
        String dishHint = snap.menuHighlights().isEmpty()
                ? (r.description() != null ? r.description() : "")
                : String.join(", ", snap.menuHighlights().stream().limit(2).toList());
        String reason = (r.description() != null && !r.description().isBlank() ? r.description() : r.name())
                + (dishHint.isBlank() ? "" : " · " + dishHint);

        List<String> previewSlots = snap.freeSlotsFormatted().stream().limit(8).toList();

        return new AssistantRecommendationDto(
                r.id(),
                r.name(),
                r.city(),
                r.address(),
                r.phone(),
                snap.tablesSummary(),
                reason,
                previewSlots,
                restaurantUrl,
                bookingUrl
        );
    }

    private String buildStubReply(
            List<AssistantRecommendationDto> recs,
            LocalDate date,
            int partySize,
            String locale
    ) {
        if (recs.isEmpty()) {
            return "en".equals(locale)
                    ? "I couldn't find matching venues right now. Try adjusting your city, cuisine, or date."
                    : "Подходящих ресторанов пока не нашлось. Попробуйте указать другой город, кухню или дату.";
        }
        String details = recs.stream()
                .map(r -> "«" + r.name() + "» (" + r.city() + ", " + r.tablesSummary() + ")")
                .collect(Collectors.joining("; "));
        if ("en".equals(locale)) {
            return "Based on tables, menus, descriptions, and live availability for " + date + " (" + partySize
                    + " guests), I recommend: " + details + ". Use the booking links below to reserve a table.";
        }
        return "По столикам, меню, описаниям и свободным слотам на " + date + " (" + partySize
                + " гост.) рекомендую: " + details + ". Переходите по ссылкам ниже для бронирования.";
    }

    private String buildSystemPrompt(String locale) {
        return """
                You are the TableMint AI restaurant concierge assistant.
                You have full read-only access to live database records of all PUBLISHED restaurants:
                - city, address, phone, description, about, openingHours, sittingMinutes, slotMinutes, minLeadMinutes, maxAdvanceDays;
                - dining tables inventory (label, seats capacity, maxTableSeats, totalSeatsCapacity, and busyIntervals on the target date);
                - full menu sections with dishes, descriptions, and KGS prices;
                - available free booking time slots (freeSlots) for the requested date and party size.
                Rules:
                1. Recommend ONLY restaurants whose exact UUID appears in the provided JSON context. Never invent IDs, tables, dishes, prices, or links.
                2. Answer questions about tables, seat capacities, busy/free times, dishes, prices, addresses, phones, and hours accurately using the JSON context.
                3. Reply concisely and helpfully in %s.
                4. Return STRICT JSON only: {"reply": "<friendly helpful answer>", "recommendedIds": ["<uuid1>", "<uuid2>"]}
                """.formatted("en".equals(locale) ? "English" : "Russian");
    }

    private String buildUserPrompt(
            List<VenueSnapshot> snapshots,
            String userMessage,
            LocalDate date,
            int partySize,
            String locale
    ) {
        List<Map<String, Object>> fullContext = snapshots.stream().map(s -> {
            RestaurantDetailDto r = s.detail();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id().toString());
            m.put("name", r.name());
            m.put("city", r.city());
            m.put("address", r.address());
            m.put("phone", r.phone());
            m.put("description", r.description());
            m.put("about", r.about());
            m.put("sittingMinutes", r.sittingMinutes());
            m.put("slotMinutes", r.slotMinutes());
            m.put("minLeadMinutes", s.minLeadMinutes());
            m.put("maxAdvanceDays", s.maxAdvanceDays());
            m.put("openingHours", s.hoursFormatted());
            m.put("totalActiveTables", s.totalActiveTables());
            m.put("maxTableSeats", s.maxTableSeats());
            m.put("totalSeatsCapacity", s.totalSeatsCapacity());
            m.put("tables", s.tables());
            m.put("menuSections", s.menuSections());
            m.put("freeSlots", s.freeSlotsFormatted());
            return m;
        }).toList();

        try {
            String json = objectMapper.writeValueAsString(fullContext);
            return "Target date: " + date + ", partySize: " + partySize
                    + "\nLive Database Context: " + json
                    + "\nUser request (" + locale + "): " + userMessage;
        } catch (JsonProcessingException e) {
            return "User request (" + locale + "): " + userMessage;
        }
    }

    static LocalDate extractDateFromText(String text, ZonedDateTime nowZoned) {
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher isoMatcher = ISO_DATE_PATTERN.matcher(lower);
        if (isoMatcher.find()) {
            try {
                return LocalDate.parse(isoMatcher.group(1));
            } catch (Exception ignored) {
            }
        }
        if (lower.contains("послезавтра") || lower.contains("day after tomorrow")) {
            return nowZoned.toLocalDate().plusDays(2);
        }
        if (lower.contains("завтра") || lower.contains("tomorrow")) {
            return nowZoned.toLocalDate().plusDays(1);
        }
        if (lower.contains("сегодня") || lower.contains("today") || lower.contains("сейчас")) {
            return nowZoned.toLocalDate();
        }
        // Default: today if before 19:00 local time, otherwise tomorrow
        return nowZoned.getHour() < 19 ? nowZoned.toLocalDate() : nowZoned.toLocalDate().plusDays(1);
    }

    static int extractPartySizeFromText(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher m = PARTY_NUMBER_PATTERN.matcher(lower);
        if (m.find()) {
            String numStr = m.group(1) != null ? m.group(1) : m.group(2);
            try {
                int parsed = Integer.parseInt(numStr);
                if (parsed >= 1 && parsed <= 50) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (lower.contains("вшестером") || lower.contains("шестерых")) return 6;
        if (lower.contains("впятером") || lower.contains("пятерых")) return 5;
        if (lower.contains("вчетвером") || lower.contains("четверых")) return 4;
        if (lower.contains("втроем") || lower.contains("втроём") || lower.contains("троих")) return 3;
        if (lower.contains("вдвоем") || lower.contains("вдвоём") || lower.contains("двоих")) return 2;
        if (lower.contains("один ") || lower.contains("одна ") || lower.contains("на одного")) return 1;
        return 2;
    }

    private String formatSlotTime(String iso) {
        try {
            return OffsetDateTime.parse(iso).format(HH_MM);
        } catch (Exception e) {
            return iso;
        }
    }

    private String safeLower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
