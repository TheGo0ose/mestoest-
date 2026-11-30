package com.tablemint.booking;

import com.tablemint.booking.model.BookingSource;
import com.tablemint.booking.service.BookingService;
import com.tablemint.booking.service.BookingService.BookingDto;
import com.tablemint.booking.service.BookingService.BookingResult;
import com.tablemint.booking.service.BookingService.CreateBookingCmd;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class BookingConcurrencyIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("tablemint_test")
            .withUsername("tablemint")
            .withPassword("tablemint");

    @DynamicPropertySource
    static void registerPgProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.seed-enabled", () -> "false");
    }

    @Autowired private BookingService bookingService;
    @Autowired private UserRepository userRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private DiningTableRepository diningTableRepository;
    @Autowired private OpeningHoursRepository openingHoursRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private Clock clock;

    @Test
    @DisplayName("B03: 50 concurrent threads on 10 tables -> 10 CONFIRMED, 40 BOOKING_NO_AVAILABILITY, 0 overlaps")
    void shouldConfirmExactly10OutOf50ConcurrentBookingsWithZeroOverlaps() throws Exception {
        AppUser owner = createUser("owner-conc-" + UUID.randomUUID() + "@tablemint.local", UserRole.OWNER);
        Restaurant restaurant = createPublishedRestaurant(owner.getId(), "Concurrency Bistro");
        for (int i = 1; i <= 10; i++) {
            createTable(restaurant.getId(), String.format("T%02d", i), 2);
        }

        Instant startsAt = nextValidSlotInstant();
        int threadCount = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger confirmedCount = new AtomicInteger();
        AtomicInteger noAvailabilityCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());
        Set<UUID> assignedTableIds = ConcurrentHashMap.newKeySet();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(15, TimeUnit.SECONDS);
                    CreateBookingCmd cmd = new CreateBookingCmd(
                            restaurant.getId(),
                            startsAt,
                            2,
                            null,
                            "Guest " + idx,
                            String.format("+996555000%03d", idx),
                            100000L + idx,
                            BookingSource.TELEGRAM,
                            true,
                            "1.0",
                            UUID.randomUUID().toString()
                    );
                    BookingResult result = bookingService.createBooking(cmd);
                    if ("CONFIRMED".equals(result.booking().status())) {
                        confirmedCount.incrementAndGet();
                        assignedTableIds.add(result.booking().tableId());
                    }
                } catch (DomainException ex) {
                    if (ex.getErrorCode() == ErrorCode.BOOKING_NO_AVAILABILITY) {
                        noAvailabilityCount.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                }
            }));
        }

        assertTrue(ready.await(15, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertTrue(unexpectedErrors.isEmpty(), () -> "Unexpected errors: " + unexpectedErrors);
        assertEquals(10, confirmedCount.get(), "Exactly 10 bookings must be CONFIRMED");
        assertEquals(40, noAvailabilityCount.get(), "Exactly 40 bookings must receive BOOKING_NO_AVAILABILITY");
        assertEquals(10, assignedTableIds.size(), "All 10 confirmed bookings must occupy distinct tables");

        Integer overlapCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM booking b1
                JOIN booking b2 ON b1.table_id = b2.table_id AND b1.id < b2.id
                WHERE b1.restaurant_id = ?
                  AND b1.status = 'CONFIRMED'
                  AND b2.status = 'CONFIRMED'
                  AND tstzrange(b1.starts_at, b1.ends_at, '[)') && tstzrange(b2.starts_at, b2.ends_at, '[)')
                """, Integer.class, restaurant.getId());
        assertEquals(0, overlapCount, "Database must contain zero overlapping CONFIRMED bookings");
    }

    @Test
    @DisplayName("B03: Table assignment selects smallest fitting table ordered by seats ASC, label ASC")
    void shouldAssignSmallestFittingTableInSeatThenLabelOrder() {
        AppUser owner = createUser("owner-order-" + UUID.randomUUID() + "@tablemint.local", UserRole.OWNER);
        Restaurant restaurant = createPublishedRestaurant(owner.getId(), "Order Bistro");
        createTable(restaurant.getId(), "A1", 2);
        createTable(restaurant.getId(), "B1", 4);
        createTable(restaurant.getId(), "B2", 4);
        createTable(restaurant.getId(), "C1", 6);

        Instant startsAt = nextValidSlotInstant();

        BookingDto b1 = bookGuest(restaurant.getId(), startsAt, 3, "+996555100001");
        BookingDto b2 = bookGuest(restaurant.getId(), startsAt, 2, "+996555100002");
        BookingDto b3 = bookGuest(restaurant.getId(), startsAt, 2, "+996555100003");
        BookingDto b4 = bookGuest(restaurant.getId(), startsAt, 2, "+996555100004");

        assertEquals("B1", b1.tableLabel());
        assertEquals("A1", b2.tableLabel());
        assertEquals("B2", b3.tableLabel());
        assertEquals("C1", b4.tableLabel());

        DomainException fifth = assertThrows(DomainException.class,
                () -> bookGuest(restaurant.getId(), startsAt, 2, "+996555100005"));
        assertEquals(ErrorCode.BOOKING_NO_AVAILABILITY, fifth.getErrorCode());
    }

    @Test
    @DisplayName("B03: Concurrent identical Idempotency-Key deduplicates and replays creation snapshot even after cancel")
    void shouldDeduplicateConcurrentIdempotencyKeyAndReplaySnapshotAfterCancel() throws Exception {
        AppUser owner = createUser("owner-idem-" + UUID.randomUUID() + "@tablemint.local", UserRole.OWNER);
        AppUser customer = createUser("cust-idem-" + UUID.randomUUID() + "@tablemint.local", UserRole.CUSTOMER);
        Restaurant restaurant = createPublishedRestaurant(owner.getId(), "Idempotency Bistro");
        createTable(restaurant.getId(), "T1", 4);
        createTable(restaurant.getId(), "T2", 4);

        Instant startsAt = nextValidSlotInstant();
        String sharedKey = UUID.randomUUID().toString();

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        List<BookingResult> results = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(15, TimeUnit.SECONDS);
                    BookingResult res = bookingService.createCustomerBooking(
                            customer.getEmail(),
                            restaurant.getId(),
                            startsAt,
                            2,
                            true,
                            "1.0",
                            sharedKey
                    );
                    results.add(res);
                } catch (Throwable t) {
                    errors.add(t);
                }
            }));
        }

        assertTrue(ready.await(15, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertTrue(errors.isEmpty(), () -> "Unexpected errors on concurrent idempotent calls: " + errors);
        assertEquals(threads, results.size());

        Set<UUID> distinctBookingIds = ConcurrentHashMap.newKeySet();
        long initialCreates = results.stream().filter(r -> !r.isReplayed()).count();
        long replays = results.stream().filter(BookingResult::isReplayed).count();
        results.forEach(r -> distinctBookingIds.add(r.booking().id()));

        assertEquals(1, distinctBookingIds.size(), "All concurrent calls with same Idempotency-Key must return same booking ID");
        assertEquals(1L, initialCreates);
        assertEquals(threads - 1L, replays);

        UUID bookingId = distinctBookingIds.iterator().next();

        // Cancel booking, then replay createCustomerBooking with same key
        BookingDto cancelled = bookingService.cancelBooking(bookingId, customer.getEmail());
        assertEquals("CANCELLED", cancelled.status());

        BookingResult replayedAfterCancel = bookingService.createCustomerBooking(
                customer.getEmail(),
                restaurant.getId(),
                startsAt,
                2,
                true,
                "1.0",
                sharedKey
        );
        assertTrue(replayedAfterCancel.isReplayed());
        assertEquals(bookingId, replayedAfterCancel.booking().id());
        assertEquals("CONFIRMED", replayedAfterCancel.booking().status(), "Replay returns stored creation snapshot");
        assertEquals("CANCELLED", bookingService.getBooking(bookingId, customer.getEmail()).status());

        // Mismatched payload with same Idempotency-Key must throw IDEMPOTENCY_KEY_MISMATCH
        DomainException mismatch = assertThrows(DomainException.class, () ->
                bookingService.createCustomerBooking(
                        customer.getEmail(),
                        restaurant.getId(),
                        startsAt,
                        4,
                        true,
                        "1.0",
                        sharedKey
                ));
        assertEquals(ErrorCode.IDEMPOTENCY_KEY_MISMATCH, mismatch.getErrorCode());
    }

    private BookingDto bookGuest(UUID restaurantId, Instant startsAt, int partySize, String phone) {
        return bookingService.createBooking(new CreateBookingCmd(
                restaurantId,
                startsAt,
                partySize,
                null,
                "Guest",
                phone,
                42L,
                BookingSource.TELEGRAM,
                true,
                "1.0",
                UUID.randomUUID().toString()
        )).booking();
    }

    private Instant nextValidSlotInstant() {
        ZoneId zone = ZoneId.of("Asia/Bishkek");
        ZonedDateTime target = Instant.now(clock).atZone(zone)
                .plusDays(2)
                .withHour(18)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        return target.toInstant();
    }

    private AppUser createUser(String email, UserRole role) {
        Instant now = Instant.now(clock);
        AppUser u = new AppUser();
        u.setEmail(email);
        u.setPasswordHash("$2a$10$abcdefghijklmnopqrstuv1234567890123456789012345678901");
        u.setDisplayName("Test " + role);
        u.setPhone("+996555000000");
        u.setRole(role);
        u.setLocale("ru");
        u.setStatus(UserStatus.ACTIVE);
        u.setMustChangePassword(false);
        u.setConsentVersion("1.0");
        u.setConsentAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        return userRepository.save(u);
    }

    private Restaurant createPublishedRestaurant(UUID ownerId, String name) {
        Instant now = Instant.now(clock);
        Restaurant r = new Restaurant();
        r.setOwnerId(ownerId);
        r.setName(name);
        r.setCity("Бишкек");
        r.setAddress("пр. Чуй, 100");
        r.setPhone("+996555111222");
        r.setTimeZone("Asia/Bishkek");
        r.setStatus(RestaurantStatus.PUBLISHED);
        r.setSittingMinutes(90);
        r.setSlotMinutes(30);
        r.setMinLeadMinutes(30);
        r.setMaxAdvanceDays(60);
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        Restaurant saved = restaurantRepository.save(r);

        for (int day = 1; day <= 7; day++) {
            OpeningHours oh = new OpeningHours();
            oh.setRestaurantId(saved.getId());
            oh.setDayOfWeek(day);
            oh.setOpensAt(LocalTime.of(10, 0));
            oh.setClosesAt(LocalTime.of(23, 0));
            openingHoursRepository.save(oh);
        }
        return saved;
    }

    private DiningTable createTable(UUID restaurantId, String label, int seats) {
        DiningTable t = new DiningTable();
        t.setRestaurantId(restaurantId);
        t.setLabel(label);
        t.setSeats(seats);
        t.setActive(true);
        return diningTableRepository.save(t);
    }
}
