package com.tablemint.stats.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.booking.model.Booking;
import com.tablemint.booking.model.BookingSource;
import com.tablemint.booking.model.BookingStatus;
import com.tablemint.booking.repository.BookingRepository;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class StatsService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Bishkek");

    private final BookingRepository bookingRepository;
    private final RestaurantRepository restaurantRepository;
    private final AuthService authService;
    private final Clock clock;

    public StatsService(
            BookingRepository bookingRepository,
            RestaurantRepository restaurantRepository,
            AuthService authService,
            Clock clock
    ) {
        this.bookingRepository = bookingRepository;
        this.restaurantRepository = restaurantRepository;
        this.authService = authService;
        this.clock = clock;
    }

    public record DailyStatsPointDto(
            LocalDate date,
            int bookings,
            int total,
            int confirmed,
            int cancelled,
            int covers
    ) {}

    public record SourceStatsPointDto(
            String source,
            int percent,
            int total,
            int confirmed,
            int cancelled,
            int covers
    ) {}

    public record BookingStatsDto(
            int totalBookings,
            int confirmedBookings,
            int totalCovers,
            int covers,
            int cancelledBookings,
            BigDecimal cancellationRate,
            int webBookings,
            int telegramBookings,
            List<DailyStatsPointDto> dailySeries,
            List<DailyStatsPointDto> days,
            List<SourceStatsPointDto> sources
    ) {}

    @Transactional(readOnly = true)
    public BookingStatsDto getBookingStats(
            UUID restaurantId,
            LocalDate fromDate,
            LocalDate toDate,
            String currentUserEmail
    ) {
        AppUser user = authService.requireActiveUser(currentUserEmail);

        List<Restaurant> targetRestaurants;
        if (restaurantId != null) {
            Restaurant r = restaurantRepository.findById(restaurantId)
                    .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND));
            if (user.getRole() == UserRole.OWNER && !r.getOwnerId().equals(user.getId())) {
                throw new DomainException(ErrorCode.NOT_FOUND);
            }
            targetRestaurants = List.of(r);
        } else {
            if (user.getRole() == UserRole.MODERATOR) {
                targetRestaurants = restaurantRepository.findAll();
            } else {
                targetRestaurants = restaurantRepository.findByOwnerId(user.getId());
            }
        }

        ZoneId zone = targetRestaurants.isEmpty()
                ? DEFAULT_ZONE
                : ZoneId.of(targetRestaurants.get(0).getTimeZone());

        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate effectiveTo = toDate != null ? toDate : today;
        LocalDate effectiveFrom = fromDate != null ? fromDate : effectiveTo.minusDays(6);

        if (effectiveTo.isBefore(effectiveFrom)) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED);
        }

        Instant fromInstant = effectiveFrom.atStartOfDay(zone).toInstant();
        Instant toInstant = effectiveTo.plusDays(1).atStartOfDay(zone).toInstant();

        List<Booking> bookings = targetRestaurants.isEmpty()
                ? Collections.emptyList()
                : bookingRepository.findByRestaurantIdInAndStartsAtBetweenOrderByStartsAtAsc(
                        targetRestaurants.stream().map(Restaurant::getId).toList(),
                        fromInstant,
                        toInstant
                );

        int totalBookings = bookings.size();
        int confirmedBookings = 0;
        int totalCovers = 0;
        int cancelledBookings = 0;

        int webTotal = 0;
        int webConfirmed = 0;
        int webCancelled = 0;
        int webCovers = 0;

        int tgTotal = 0;
        int tgConfirmed = 0;
        int tgCancelled = 0;
        int tgCovers = 0;

        // [0]=total, [1]=confirmed, [2]=cancelled, [3]=covers
        Map<LocalDate, int[]> dailyMap = new LinkedHashMap<>();
        LocalDate cursor = effectiveFrom;
        while (!cursor.isAfter(effectiveTo)) {
            dailyMap.put(cursor, new int[]{0, 0, 0, 0});
            cursor = cursor.plusDays(1);
        }

        for (Booking b : bookings) {
            boolean isCancelled = b.getStatus() == BookingStatus.CANCELLED;
            if (isCancelled) {
                cancelledBookings++;
            } else {
                confirmedBookings++;
                totalCovers += b.getPartySize();
            }

            if (b.getSource() == BookingSource.WEB) {
                webTotal++;
                if (isCancelled) {
                    webCancelled++;
                } else {
                    webConfirmed++;
                    webCovers += b.getPartySize();
                }
            } else if (b.getSource() == BookingSource.TELEGRAM) {
                tgTotal++;
                if (isCancelled) {
                    tgCancelled++;
                } else {
                    tgConfirmed++;
                    tgCovers += b.getPartySize();
                }
            }

            LocalDate bookingDate = b.getStartsAt().atZone(zone).toLocalDate();
            int[] counts = dailyMap.get(bookingDate);
            if (counts != null) {
                counts[0] += 1;
                if (isCancelled) {
                    counts[2] += 1;
                } else {
                    counts[1] += 1;
                    counts[3] += b.getPartySize();
                }
            }
        }

        BigDecimal cancellationRate = totalBookings == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(cancelledBookings)
                        .divide(BigDecimal.valueOf(totalBookings), 2, RoundingMode.HALF_UP);

        List<DailyStatsPointDto> dailySeries = dailyMap.entrySet().stream()
                .map(e -> new DailyStatsPointDto(
                        e.getKey(),
                        e.getValue()[0],
                        e.getValue()[0],
                        e.getValue()[1],
                        e.getValue()[2],
                        e.getValue()[3]
                ))
                .toList();

        int webPct = totalBookings == 0 ? 0 : Math.round((webTotal * 100.0f) / totalBookings);
        int tgPct = totalBookings == 0 ? 0 : (100 - webPct);

        List<SourceStatsPointDto> sources = List.of(
                new SourceStatsPointDto("WEB", webPct, webTotal, webConfirmed, webCancelled, webCovers),
                new SourceStatsPointDto("TELEGRAM", tgPct, tgTotal, tgConfirmed, tgCancelled, tgCovers)
        );

        return new BookingStatsDto(
                totalBookings,
                confirmedBookings,
                totalCovers,
                totalCovers,
                cancelledBookings,
                cancellationRate,
                webTotal,
                tgTotal,
                dailySeries,
                dailySeries,
                sources
        );
    }
}
