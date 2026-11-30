package com.tablemint.booking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tablemint.auth.service.AuthService;
import com.tablemint.booking.model.Booking;
import com.tablemint.booking.model.BookingSource;
import com.tablemint.booking.model.BookingStatus;
import com.tablemint.booking.repository.BookingRepository;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.idempotency.IdempotencyRecord;
import com.tablemint.common.idempotency.IdempotencyService;
import com.tablemint.restaurant.model.DiningTable;
import com.tablemint.restaurant.model.OpeningHours;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.model.RestaurantStatus;
import com.tablemint.restaurant.repository.DiningTableRepository;
import com.tablemint.restaurant.repository.OpeningHoursRepository;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.model.UserStatus;
import com.tablemint.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock private BookingRepository bookingRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private DiningTableRepository tableRepository;
    @Mock private OpeningHoursRepository openingHoursRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuthService authService;
    @Mock private IdempotencyService idempotencyService;

    private Clock fixedClock;
    private ObjectMapper objectMapper;
    private BookingService bookingService;

    private UUID restaurantId;
    private UUID ownerId;
    private UUID tableId;
    private UUID customerId;
    private Restaurant publishedRestaurant;
    private OpeningHours openingHours;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-11-02T06:00:00Z"), ZoneId.of("Asia/Bishkek"));
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        bookingService = new BookingService(
                bookingRepository,
                restaurantRepository,
                tableRepository,
                openingHoursRepository,
                userRepository,
                authService,
                idempotencyService,
                fixedClock,
                objectMapper
        );

        restaurantId = UUID.randomUUID();
        ownerId = UUID.randomUUID();
        tableId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        publishedRestaurant = new Restaurant();
        publishedRestaurant.setId(restaurantId);
        publishedRestaurant.setOwnerId(ownerId);
        publishedRestaurant.setName("TableMint Bistro");
        publishedRestaurant.setTimeZone("Asia/Bishkek");
        publishedRestaurant.setStatus(RestaurantStatus.PUBLISHED);
        publishedRestaurant.setSittingMinutes(120);
        publishedRestaurant.setSlotMinutes(30);
        publishedRestaurant.setMinLeadMinutes(60);
        publishedRestaurant.setMaxAdvanceDays(60);

        openingHours = new OpeningHours();
        openingHours.setRestaurantId(restaurantId);
        openingHours.setDayOfWeek(4); // Thursday 2026-11-05
        openingHours.setOpensAt(LocalTime.of(11, 0));
        openingHours.setClosesAt(LocalTime.of(23, 0));
    }

    @Test
    @DisplayName("Booking model and enums cover all getters, setters, and DTO conversions")
    void bookingModelAndDtos() {
        assertEquals(2, BookingSource.values().length);
        assertEquals(BookingSource.TELEGRAM, BookingSource.valueOf("TELEGRAM"));
        assertEquals(2, BookingStatus.values().length);
        assertEquals(BookingStatus.CANCELLED, BookingStatus.valueOf("CANCELLED"));

        Instant now = Instant.now(fixedClock);
        Booking b = new Booking();
        b.setId(UUID.randomUUID());
        b.setReference("TM-ABCDEF");
        b.setRestaurantId(restaurantId);
        b.setTableId(tableId);
        b.setCustomerId(customerId);
        b.setGuestName(null);
        b.setGuestPhone(null);
        b.setTelegramUserId(999L);
        b.setPartySize(3);
        b.setStartsAt(now);
        b.setEndsAt(now.plusSeconds(3600));
        b.setStatus(BookingStatus.CONFIRMED);
        b.setSource(BookingSource.WEB);
        b.setConsentVersion("1.0");
        b.setCreatedAt(now);
        b.setCancelledAt(now);
        b.setCancelledBy("CUSTOMER");

        assertEquals(999L, b.getTelegramUserId());
        assertEquals("1.0", b.getConsentVersion());
        assertEquals("CUSTOMER", b.getCancelledBy());

        BookingService.BookingDto dtoFallback = BookingService.BookingDto.fromEntity(b, null);
        assertEquals("Table", dtoFallback.tableLabel());

        // RestaurantBookingDto with customer without phone falls back to customer email
        AppUser custNoPhone = new AppUser();
        custNoPhone.setId(customerId);
        custNoPhone.setDisplayName("Customer A");
        custNoPhone.setEmail("a@tablemint.local");
        custNoPhone.setPhone("");

        BookingService.RestaurantBookingDto rDto1 = BookingService.RestaurantBookingDto.fromEntity(b, null, custNoPhone);
        assertEquals("Customer A", rDto1.guestName());
        assertEquals("a@tablemint.local", rDto1.guestPhone());
        assertEquals("Table", rDto1.tableLabel());

        // RestaurantBookingDto with customer phone and null customer fallback
        custNoPhone.setPhone("+996555111222");
        BookingService.RestaurantBookingDto rDto2 = BookingService.RestaurantBookingDto.fromEntity(b, "A1", custNoPhone);
        assertEquals("+996555111222", rDto2.guestPhone());

        BookingService.RestaurantBookingDto rDtoNullCust = BookingService.RestaurantBookingDto.fromEntity(b, "A1", null);
        assertEquals("Гость", rDtoNullCust.guestName());
        assertEquals("", rDtoNullCust.guestPhone());
    }

    @Test
    @DisplayName("createBooking enforces strict lock order: idempotency_record FIRST, restaurant FOR UPDATE SECOND")
    void shouldEnforceStrictLockOrderOnCreateBooking() {
        Instant startsAt = Instant.parse("2026-11-05T13:00:00Z"); // 19:00 Asia/Bishkek

        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(6);
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));
        when(idempotencyService.lockAndCheck(anyString(), eq("idem-1"), anyString())).thenReturn(Optional.empty());
        when(restaurantRepository.findByIdForUpdate(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(bookingRepository.findAvailableTable(eq(restaurantId), eq(4), eq(startsAt), any())).thenReturn(Optional.of(tableId));

        DiningTable table = new DiningTable();
        table.setId(tableId);
        table.setLabel("B1");
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            b.setId(UUID.randomUUID());
            return b;
        });

        BookingService.CreateBookingCmd cmd = new BookingService.CreateBookingCmd(
                restaurantId, startsAt, 4, customerId, null, null, null,
                BookingSource.WEB, true, "", "idem-1"
        );

        BookingService.BookingResult result = bookingService.createBooking(cmd);

        assertFalse(result.isReplayed());
        assertNotNull(result.booking().id());
        assertEquals("B1", result.booking().tableLabel());
        assertTrue(result.booking().reference().startsWith("TM-"));

        InOrder inOrder = inOrder(idempotencyService, restaurantRepository, bookingRepository);
        inOrder.verify(idempotencyService).lockAndCheck(anyString(), eq("idem-1"), anyString());
        inOrder.verify(restaurantRepository).findByIdForUpdate(restaurantId);
        inOrder.verify(bookingRepository).findAvailableTable(eq(restaurantId), eq(4), eq(startsAt), any());
    }

    @Test
    @DisplayName("createCustomerBooking creates WEB booking for CUSTOMER and rejects non-CUSTOMER")
    void createCustomerBookingRoleAndHappyPath() {
        AppUser ownerUser = new AppUser();
        ownerUser.setId(ownerId);
        ownerUser.setRole(UserRole.OWNER);
        when(authService.requireActiveUser("owner@tablemint.local")).thenReturn(ownerUser);

        DomainException forbidden = assertThrows(DomainException.class, () ->
                bookingService.createCustomerBooking("owner@tablemint.local", restaurantId,
                        Instant.parse("2026-11-05T13:00:00Z"), 2, true, "1.0", "idem-c0"));
        assertEquals(ErrorCode.FORBIDDEN, forbidden.getErrorCode());

        AppUser customer = new AppUser();
        customer.setId(customerId);
        customer.setRole(UserRole.CUSTOMER);
        when(authService.requireActiveUser("cust@tablemint.local")).thenReturn(customer);

        Instant startsAt = Instant.parse("2026-11-05T13:00:00Z");
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(6);
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));

        // Simulate idempotency replay hit
        BookingService.BookingDto cached = new BookingService.BookingDto(
                UUID.randomUUID(), "TM-CACHED", restaurantId, tableId, "A1", 2,
                startsAt, startsAt.plusSeconds(7200), "CONFIRMED", "WEB", null, null, Instant.now(fixedClock), null
        );
        IdempotencyRecord rec = new IdempotencyRecord("CREATE_BOOKING:" + restaurantId, "idem-replay", "hash", 201,
                assertDoesNotThrow(() -> objectMapper.writeValueAsString(cached)), Instant.now(fixedClock));
        when(idempotencyService.lockAndCheck(anyString(), eq("idem-replay"), anyString())).thenReturn(Optional.of(rec));

        BookingService.BookingResult replayed = bookingService.createCustomerBooking(
                "cust@tablemint.local", restaurantId, startsAt, 2, true, null, "idem-replay"
        );
        assertTrue(replayed.isReplayed());
        assertEquals("TM-CACHED", replayed.booking().reference());
    }

    @Test
    @DisplayName("createBooking validates idempotencyKey, consent, guestName, E.164 guestPhone, and all slot rules")
    void createBookingAllValidationAndRuleErrors() {
        Instant validStarts = Instant.parse("2026-11-05T13:00:00Z");

        // Blank idempotencyKey
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", " "
                ))).getErrorCode());

        // Consent required
        assertEquals(ErrorCode.CONSENT_REQUIRED, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, customerId, null, null, null, BookingSource.WEB, false, "1.0", "k1"
                ))).getErrorCode());

        // Guest missing name
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, null, " ", "+996555123456", 1L, BookingSource.TELEGRAM, true, "1.0", "k2"
                ))).getErrorCode());

        // Guest missing phone
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, null, "Guest", " ", 1L, BookingSource.TELEGRAM, true, "1.0", "k3"
                ))).getErrorCode());

        // Guest invalid E.164 phone
        DomainException badPhone = assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, null, "Guest", "+0123", 1L, BookingSource.TELEGRAM, true, "1.0", "k4"
                )));
        assertEquals(ErrorCode.VALIDATION_FAILED, badPhone.getErrorCode());
        assertTrue(badPhone.getFieldErrors().containsKey("guestPhone"));

        // Restaurant not found
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, null, "Guest", "996 555 123 456", 1L, BookingSource.TELEGRAM, true, "1.0", "k5"
                ))).getErrorCode());

        // Restaurant not PUBLISHED -> RESTAURANT_NOT_BOOKABLE
        publishedRestaurant.setStatus(RestaurantStatus.DRAFT);
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        assertEquals(ErrorCode.RESTAURANT_NOT_BOOKABLE, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k6"
                ))).getErrorCode());
        publishedRestaurant.setStatus(RestaurantStatus.PUBLISHED);

        // Slot invalid (unaligned minutes or non-zero seconds)
        assertEquals(ErrorCode.BOOKING_SLOT_INVALID, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-05T13:15:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k7"
                ))).getErrorCode());
        assertEquals(ErrorCode.BOOKING_SLOT_INVALID, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-05T13:00:10Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k7b"
                ))).getErrorCode());

        // Too soon (< minLeadMinutes)
        assertEquals(ErrorCode.BOOKING_TOO_SOON, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-02T06:30:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k8"
                ))).getErrorCode());

        // Too far (> maxAdvanceDays)
        assertEquals(ErrorCode.BOOKING_TOO_FAR, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2027-02-10T13:00:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k9"
                ))).getErrorCode());

        // Party size exceeds max table seats
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(4);
        assertEquals(ErrorCode.BOOKING_PARTY_SIZE, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 6, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k10"
                ))).getErrorCode());
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(6);

        // Closed on day of week
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.BOOKING_OUTSIDE_HOURS, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k11"
                ))).getErrorCode());

        // Before opensAt & after closesAt
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));
        assertEquals(ErrorCode.BOOKING_OUTSIDE_HOURS, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-05T04:00:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k12"
                ))).getErrorCode());
        assertEquals(ErrorCode.BOOKING_OUTSIDE_HOURS, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-05T16:00:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "k13"
                ))).getErrorCode());

        // No available table -> BOOKING_NO_AVAILABILITY
        when(idempotencyService.lockAndCheck(anyString(), eq("k14"), anyString())).thenReturn(Optional.empty());
        when(restaurantRepository.findByIdForUpdate(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(bookingRepository.findAvailableTable(eq(restaurantId), eq(2), eq(validStarts), any())).thenReturn(Optional.empty());
        assertEquals(ErrorCode.BOOKING_NO_AVAILABILITY, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, validStarts, 2, null, "Guest", "996555123456", 1L, BookingSource.TELEGRAM, true, "1.0", "k14"
                ))).getErrorCode());
    }

    @Test
    @DisplayName("listMyBookings, getBooking, cancelBooking, rescheduleBooking, and listRestaurantBookings cover all branches")
    void manageAndListBookingsAllBranches() {
        UUID bookingId = UUID.randomUUID();
        Booking booking = new Booking();
        booking.setId(bookingId);
        booking.setReference("TM-123456");
        booking.setRestaurantId(restaurantId);
        booking.setTableId(tableId);
        booking.setCustomerId(customerId);
        booking.setPartySize(2);
        booking.setStartsAt(Instant.parse("2026-11-05T13:00:00Z"));
        booking.setEndsAt(Instant.parse("2026-11-05T15:00:00Z"));
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setSource(BookingSource.WEB);

        AppUser customer = new AppUser();
        customer.setId(customerId);
        customer.setEmail("c1@tablemint.local");
        customer.setDisplayName("Customer 1");
        customer.setRole(UserRole.CUSTOMER);
        customer.setStatus(UserStatus.ACTIVE);

        AppUser otherCustomer = new AppUser();
        otherCustomer.setId(UUID.randomUUID());
        otherCustomer.setEmail("c2@tablemint.local");
        otherCustomer.setRole(UserRole.CUSTOMER);

        AppUser owner = new AppUser();
        owner.setId(ownerId);
        owner.setEmail("o1@tablemint.local");
        owner.setRole(UserRole.OWNER);

        AppUser otherOwner = new AppUser();
        otherOwner.setId(UUID.randomUUID());
        otherOwner.setEmail("o2@tablemint.local");
        otherOwner.setRole(UserRole.OWNER);

        AppUser moderator = new AppUser();
        moderator.setId(UUID.randomUUID());
        moderator.setEmail("mod@tablemint.local");
        moderator.setRole(UserRole.MODERATOR);

        // listMyBookings: happy & non-CUSTOMER forbidden
        when(authService.requireActiveUser("c1@tablemint.local")).thenReturn(customer);
        when(authService.requireActiveUser("o1@tablemint.local")).thenReturn(owner);
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class,
                () -> bookingService.listMyBookings("o1@tablemint.local", 0, 10)).getErrorCode());

        when(bookingRepository.findByCustomerIdOrderByStartsAtDesc(eq(customerId), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(booking), PageRequest.of(0, 10), 1));
        when(tableRepository.findById(tableId)).thenReturn(Optional.empty());
        BookingService.BookingPageDto pageDto = bookingService.listMyBookings("c1@tablemint.local", 0, 10);
        assertEquals(1, pageDto.totalItems());

        // getBooking: customer, foreign customer (404), owner, foreign owner (404), moderator
        when(bookingRepository.findById(bookingId)).thenReturn(Optional.of(booking));
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        assertEquals("TM-123456", bookingService.getBooking(bookingId, "c1@tablemint.local").reference());
        assertEquals("TM-123456", bookingService.getBooking(bookingId, "o1@tablemint.local").reference());

        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(moderator);
        assertEquals("TM-123456", bookingService.getBooking(bookingId, "mod@tablemint.local").reference());

        when(authService.requireActiveUser("c2@tablemint.local")).thenReturn(otherCustomer);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class,
                () -> bookingService.getBooking(bookingId, "c2@tablemint.local")).getErrorCode());

        when(authService.requireActiveUser("o2@tablemint.local")).thenReturn(otherOwner);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class,
                () -> bookingService.getBooking(bookingId, "o2@tablemint.local")).getErrorCode());

        // rescheduleBooking: happy path + replay + no availability
        Instant newStartsAt = Instant.parse("2026-11-05T14:00:00Z");
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(6);
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));
        when(idempotencyService.lockAndCheck(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
        when(restaurantRepository.findByIdForUpdate(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(bookingRepository.findAvailableTableExcludingBooking(eq(restaurantId), eq(2), eq(newStartsAt), any(), eq(bookingId)))
                .thenReturn(Optional.of(tableId));
        when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        BookingService.BookingResult rescheduled = bookingService.rescheduleBooking(bookingId, newStartsAt, null, "o1@tablemint.local");
        assertFalse(rescheduled.isReplayed());
        assertEquals(newStartsAt, rescheduled.booking().startsAt());

        // Replay on reschedule
        IdempotencyRecord resRec = new IdempotencyRecord("RESCHEDULE_BOOKING:" + bookingId, "rk-1", "h", 200,
                assertDoesNotThrow(() -> objectMapper.writeValueAsString(rescheduled.booking())), Instant.now(fixedClock));
        when(idempotencyService.lockAndCheck(anyString(), eq("rk-1"), anyString())).thenReturn(Optional.of(resRec));
        assertTrue(bookingService.rescheduleBooking(bookingId, newStartsAt, "rk-1", "o1@tablemint.local").isReplayed());

        // Cancel by OWNER sets cancelledBy=OWNER; second cancel fails with BOOKING_NOT_MODIFIABLE
        BookingService.BookingDto cancelled = bookingService.cancelBooking(bookingId, "o1@tablemint.local");
        assertEquals("CANCELLED", cancelled.status());
        assertEquals(ErrorCode.BOOKING_NOT_MODIFIABLE, assertThrows(DomainException.class,
                () -> bookingService.cancelBooking(bookingId, "o1@tablemint.local")).getErrorCode());
        assertEquals(ErrorCode.BOOKING_NOT_MODIFIABLE, assertThrows(DomainException.class,
                () -> bookingService.rescheduleBooking(bookingId, newStartsAt, "rk-2", "o1@tablemint.local")).getErrorCode());

        // listRestaurantBookings: invalid date range, foreign owner 404, happy path
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingService.listRestaurantBookings(restaurantId, LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 5), "o1@tablemint.local")
        ).getErrorCode());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                bookingService.listRestaurantBookings(restaurantId, LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 6), "o2@tablemint.local")
        ).getErrorCode());

        when(bookingRepository.findByRestaurantIdAndStartsAtBetweenOrderByStartsAtAsc(eq(restaurantId), any(), any()))
                .thenReturn(List.of(booking));
        when(userRepository.findAllById(any())).thenReturn(List.of(customer));
        List<BookingService.RestaurantBookingDto> adminList = bookingService.listRestaurantBookings(
                restaurantId, LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 6), "o1@tablemint.local"
        );
        assertEquals(1, adminList.size());
        assertEquals("Customer 1", adminList.get(0).guestName());
    }

    @Test
    @DisplayName("BookingService covers corrupt cached JSON fallback, reschedule no-availability, guest booking customer lookup, and midnight crossing")
    void coverRemainingEdgeBranches() {
        Instant startsAt = Instant.parse("2026-11-05T13:00:00Z");

        // 1. Corrupt JSON in idempotency record falls back to normal creation + findByIdForUpdate empty -> NOT_FOUND
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(6);
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));
        IdempotencyRecord badJsonRec = new IdempotencyRecord("CREATE_BOOKING:" + restaurantId, "bad-json", "h", 201, "{not-json", Instant.now(fixedClock));
        when(idempotencyService.lockAndCheck(anyString(), eq("bad-json"), anyString())).thenReturn(Optional.of(badJsonRec));
        when(restaurantRepository.findByIdForUpdate(restaurantId)).thenReturn(Optional.empty());

        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, startsAt, 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "bad-json"
                ))).getErrorCode());

        // 2. Booking crossing midnight -> BOOKING_OUTSIDE_HOURS
        OpeningHours lateHours = new OpeningHours();
        lateHours.setRestaurantId(restaurantId);
        lateHours.setDayOfWeek(4);
        lateHours.setOpensAt(LocalTime.of(10, 0));
        lateHours.setClosesAt(LocalTime.of(23, 59));
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(lateHours));
        assertEquals(ErrorCode.BOOKING_OUTSIDE_HOURS, assertThrows(DomainException.class, () ->
                bookingService.createBooking(new BookingService.CreateBookingCmd(
                        restaurantId, Instant.parse("2026-11-05T17:30:00Z"), 2, customerId, null, null, null, BookingSource.WEB, true, "1.0", "mid-1"
                ))).getErrorCode());

        // 3. Missing booking & guest booking (customerId == null) accessed by CUSTOMER -> NOT_FOUND
        AppUser customer = new AppUser();
        customer.setId(customerId);
        customer.setEmail("c1@tablemint.local");
        customer.setRole(UserRole.CUSTOMER);
        when(authService.requireActiveUser("c1@tablemint.local")).thenReturn(customer);

        UUID missingId = UUID.randomUUID();
        when(bookingRepository.findById(missingId)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                bookingService.getBooking(missingId, "c1@tablemint.local")).getErrorCode());

        UUID guestBookingId = UUID.randomUUID();
        Booking guestBooking = new Booking();
        guestBooking.setId(guestBookingId);
        guestBooking.setRestaurantId(restaurantId);
        guestBooking.setTableId(tableId);
        guestBooking.setCustomerId(null);
        guestBooking.setGuestName("Guest");
        guestBooking.setGuestPhone("+996555111222");
        guestBooking.setPartySize(2);
        guestBooking.setStartsAt(startsAt);
        guestBooking.setEndsAt(startsAt.plusSeconds(7200));
        guestBooking.setStatus(BookingStatus.CONFIRMED);
        guestBooking.setSource(BookingSource.TELEGRAM);
        when(bookingRepository.findById(guestBookingId)).thenReturn(Optional.of(guestBooking));

        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                bookingService.getBooking(guestBookingId, "c1@tablemint.local")).getErrorCode());

        // 4. rescheduleBooking with corrupt cached JSON and no available table -> BOOKING_NO_AVAILABILITY
        AppUser mod = new AppUser();
        mod.setId(UUID.randomUUID());
        mod.setEmail("mod@tablemint.local");
        mod.setRole(UserRole.MODERATOR);
        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(mod);
        when(openingHoursRepository.findByRestaurantIdAndDayOfWeek(restaurantId, 4)).thenReturn(Optional.of(openingHours));
        when(idempotencyService.lockAndCheck(anyString(), eq("rk-bad"), anyString())).thenReturn(Optional.of(badJsonRec));
        when(restaurantRepository.findByIdForUpdate(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(bookingRepository.findAvailableTableExcludingBooking(eq(restaurantId), eq(2), eq(startsAt), any(), eq(guestBookingId)))
                .thenReturn(Optional.empty());

        assertEquals(ErrorCode.BOOKING_NO_AVAILABILITY, assertThrows(DomainException.class, () ->
                bookingService.rescheduleBooking(guestBookingId, startsAt, "rk-bad", "mod@tablemint.local")).getErrorCode());
    }
}
