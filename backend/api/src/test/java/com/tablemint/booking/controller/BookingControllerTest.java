package com.tablemint.booking.controller;

import com.tablemint.booking.service.BookingService;
import com.tablemint.booking.service.BookingService.BookingDto;
import com.tablemint.booking.service.BookingService.BookingPageDto;
import com.tablemint.booking.service.BookingService.BookingResult;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingControllerTest {

    @Mock private BookingService bookingService;

    private BookingController bookingController;
    private GuestBookingController guestBookingController;
    private Authentication customerAuth;
    private BookingDto sampleDto;

    @BeforeEach
    void setUp() {
        bookingController = new BookingController(bookingService);
        guestBookingController = new GuestBookingController(bookingService);
        customerAuth = new UsernamePasswordAuthenticationToken(
                "customer@tablemint.local",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))
        );
        UUID id = UUID.randomUUID();
        sampleDto = new BookingDto(
                id, "TM-123456", id, id, "A1", 2,
                Instant.parse("2026-11-27T13:00:00Z"), Instant.parse("2026-11-27T15:00:00Z"),
                "CONFIRMED", "WEB", null, null, Instant.now(), null
        );
    }

    @Test
    @DisplayName("BookingController covers create (partySize & guests fallback, replay header, invalid partySize), list, get, cancel, reschedule, and auth check")
    void bookingControllerAllBranches() {
        UUID restId = UUID.randomUUID();
        Instant startsAt = Instant.parse("2026-11-27T13:00:00Z");

        when(bookingService.createCustomerBooking(eq("customer@tablemint.local"), eq(restId), eq(startsAt), eq(3), eq(true), eq("1.0"), anyString()))
                .thenReturn(new BookingResult(sampleDto, true));

        // Guests fallback + null consentAccepted + blank consentVersion + Idempotent-Replayed header
        ResponseEntity<BookingDto> createdReplay = bookingController.createBooking(
                "idem-1",
                new BookingController.CreateBookingRequest(restId, startsAt, null, 3, null, ""),
                customerAuth
        );
        assertEquals(HttpStatus.CREATED, createdReplay.getStatusCode());
        assertEquals("true", createdReplay.getHeaders().getFirst("Idempotent-Replayed"));

        // Non-replayed create with explicit partySize
        when(bookingService.createCustomerBooking(eq("customer@tablemint.local"), eq(restId), eq(startsAt), eq(2), eq(true), eq("2.0"), eq("idem-2")))
                .thenReturn(new BookingResult(sampleDto, false));
        ResponseEntity<BookingDto> createdFresh = bookingController.createBooking(
                "idem-2",
                new BookingController.CreateBookingRequest(restId, startsAt, 2, null, true, "2.0"),
                customerAuth
        );
        assertNull(createdFresh.getHeaders().getFirst("Idempotent-Replayed"));

        // Invalid partySize (null or < 1)
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingController.createBooking("idem-3",
                        new BookingController.CreateBookingRequest(restId, startsAt, null, null, true, "1.0"),
                        customerAuth)
        ).getErrorCode());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                bookingController.createBooking("idem-4",
                        new BookingController.CreateBookingRequest(restId, startsAt, 0, null, true, "1.0"),
                        customerAuth)
        ).getErrorCode());

        // Unauthenticated checks (null & unauthenticated token)
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                bookingController.listMyBookings(0, 20, null)).getErrorCode());
        Authentication unauth = new UsernamePasswordAuthenticationToken("x", "y");
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                bookingController.getBooking(restId, unauth)).getErrorCode());

        // list, get, cancel, reschedule (fresh & replayed)
        when(bookingService.listMyBookings("customer@tablemint.local", 0, 20))
                .thenReturn(new BookingPageDto(List.of(sampleDto), 0, 20, 1));
        assertEquals(1, bookingController.listMyBookings(0, 20, customerAuth).getBody().totalItems());

        when(bookingService.getBooking(sampleDto.id(), "customer@tablemint.local")).thenReturn(sampleDto);
        assertEquals("TM-123456", bookingController.getBooking(sampleDto.id(), customerAuth).getBody().reference());

        when(bookingService.cancelBooking(sampleDto.id(), "customer@tablemint.local")).thenReturn(sampleDto);
        assertEquals(HttpStatus.OK, bookingController.cancelBooking(sampleDto.id(), customerAuth).getStatusCode());

        when(bookingService.rescheduleBooking(sampleDto.id(), startsAt, "rk-1", "customer@tablemint.local"))
                .thenReturn(new BookingResult(sampleDto, true));
        ResponseEntity<BookingDto> resReplay = bookingController.rescheduleBooking(
                sampleDto.id(), "rk-1", new BookingController.RescheduleBookingRequest(startsAt), customerAuth
        );
        assertEquals("true", resReplay.getHeaders().getFirst("Idempotent-Replayed"));

        when(bookingService.rescheduleBooking(sampleDto.id(), startsAt, null, "customer@tablemint.local"))
                .thenReturn(new BookingResult(sampleDto, false));
        ResponseEntity<BookingDto> resFresh = bookingController.rescheduleBooking(
                sampleDto.id(), null, new BookingController.RescheduleBookingRequest(startsAt), customerAuth
        );
        assertNull(resFresh.getHeaders().getFirst("Idempotent-Replayed"));
    }

    @Test
    @DisplayName("GuestBookingController covers fresh and replayed guest bookings")
    void guestBookingControllerAllBranches() {
        UUID restId = UUID.randomUUID();
        Instant startsAt = Instant.parse("2026-11-27T13:00:00Z");
        GuestBookingController.CreateGuestBookingRequest req = new GuestBookingController.CreateGuestBookingRequest(
                restId, startsAt, 2, "Aidana", "+996555123456", 777L, true, "1.0"
        );

        when(bookingService.createBooking(any()))
                .thenReturn(new BookingResult(sampleDto, false))
                .thenReturn(new BookingResult(sampleDto, true));

        ResponseEntity<BookingDto> r1 = guestBookingController.createGuestBooking("g-1", req);
        assertEquals(HttpStatus.CREATED, r1.getStatusCode());
        assertNull(r1.getHeaders().getFirst("Idempotent-Replayed"));

        ResponseEntity<BookingDto> r2 = guestBookingController.createGuestBooking("g-1", req);
        assertEquals("true", r2.getHeaders().getFirst("Idempotent-Replayed"));
    }
}
