package com.tablemint.stats.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.booking.model.Booking;
import com.tablemint.booking.model.BookingSource;
import com.tablemint.booking.model.BookingStatus;
import com.tablemint.booking.repository.BookingRepository;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {

    @Mock private BookingRepository bookingRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private AuthService authService;

    private StatsService statsService;
    private UUID restaurantId;
    private UUID ownerId;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-11-06T06:00:00Z"), ZoneId.of("Asia/Bishkek"));
        statsService = new StatsService(bookingRepository, restaurantRepository, authService, fixedClock);

        restaurantId = UUID.randomUUID();
        ownerId = UUID.randomUUID();

        restaurant = new Restaurant();
        restaurant.setId(restaurantId);
        restaurant.setOwnerId(ownerId);
        restaurant.setTimeZone("Asia/Bishkek");
    }

    @Test
    @DisplayName("getBookingStats computes totals, cancellation rate, daily series, and source breakdown")
    void shouldComputeBookingStats() {
        AppUser owner = new AppUser();
        owner.setId(ownerId);
        owner.setRole(UserRole.OWNER);

        Booking b1 = new Booking();
        b1.setRestaurantId(restaurantId);
        b1.setPartySize(4);
        b1.setStatus(BookingStatus.CONFIRMED);
        b1.setSource(BookingSource.WEB);
        b1.setStartsAt(Instant.parse("2026-11-05T13:00:00Z")); // 2026-11-05 19:00 Bishkek

        Booking b2 = new Booking();
        b2.setRestaurantId(restaurantId);
        b2.setPartySize(2);
        b2.setStatus(BookingStatus.CANCELLED);
        b2.setSource(BookingSource.TELEGRAM);
        b2.setStartsAt(Instant.parse("2026-11-05T14:00:00Z"));

        when(authService.requireActiveUser("owner1@tablemint.local")).thenReturn(owner);
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        when(bookingRepository.findByRestaurantIdInAndStartsAtBetweenOrderByStartsAtAsc(any(), any(), any()))
                .thenReturn(List.of(b1, b2));

        StatsService.BookingStatsDto stats = statsService.getBookingStats(
                restaurantId,
                LocalDate.of(2026, 11, 5),
                LocalDate.of(2026, 11, 6),
                "owner1@tablemint.local"
        );

        assertEquals(2, stats.totalBookings());
        assertEquals(1, stats.confirmedBookings());
        assertEquals(4, stats.totalCovers());
        assertEquals(4, stats.covers());
        assertEquals(1, stats.cancelledBookings());
        assertEquals(new BigDecimal("0.50"), stats.cancellationRate());
        assertEquals(1, stats.webBookings());
        assertEquals(1, stats.telegramBookings());
        assertEquals(2, stats.dailySeries().size());
        assertEquals(2, stats.dailySeries().get(0).bookings());
        assertEquals(1, stats.dailySeries().get(0).confirmed());
        assertEquals(1, stats.dailySeries().get(0).cancelled());
        assertEquals(4, stats.dailySeries().get(0).covers());
        assertEquals(2, stats.sources().size());
        assertEquals(50, stats.sources().get(0).percent());
    }

    @Test
    @DisplayName("getBookingStats supports default 7-day window for MODERATOR and empty OWNER, and rejects invalid date range or foreign restaurant")
    void shouldHandleDefaultsEmptyAndErrors() {
        AppUser mod = new AppUser();
        mod.setId(UUID.randomUUID());
        mod.setRole(UserRole.MODERATOR);

        AppUser foreignOwner = new AppUser();
        foreignOwner.setId(UUID.randomUUID());
        foreignOwner.setRole(UserRole.OWNER);

        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(mod);
        when(restaurantRepository.findAll()).thenReturn(List.of());

        StatsService.BookingStatsDto emptyStats = statsService.getBookingStats(null, null, null, "mod@tablemint.local");
        assertEquals(0, emptyStats.totalBookings());
        assertEquals(new BigDecimal("0.00"), emptyStats.cancellationRate());
        assertEquals(7, emptyStats.days().size());

        when(authService.requireActiveUser("foreign@tablemint.local")).thenReturn(foreignOwner);
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        org.junit.jupiter.api.Assertions.assertThrows(com.tablemint.common.error.DomainException.class, () ->
                statsService.getBookingStats(restaurantId, null, null, "foreign@tablemint.local"));

        org.junit.jupiter.api.Assertions.assertThrows(com.tablemint.common.error.DomainException.class, () ->
                statsService.getBookingStats(null, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 5), "mod@tablemint.local"));
    }
}
