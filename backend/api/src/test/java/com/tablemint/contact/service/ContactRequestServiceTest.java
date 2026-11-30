package com.tablemint.contact.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.booking.model.BookingSource;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.ratelimit.RateLimitService;
import com.tablemint.contact.model.ContactRequest;
import com.tablemint.contact.model.ContactRequestStatus;
import com.tablemint.contact.repository.ContactRequestRepository;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.model.RestaurantStatus;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContactRequestServiceTest {

    @Mock private ContactRequestRepository contactRequestRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private AuthService authService;

    private Clock clock;
    private RateLimitService rateLimitService;
    private ContactRequestService contactRequestService;
    private UUID restaurantId;
    private UUID ownerId;
    private Restaurant publishedRestaurant;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-11-02T06:00:00Z"), ZoneId.of("Asia/Bishkek"));
        rateLimitService = new RateLimitService(clock);
        contactRequestService = new ContactRequestService(
                contactRequestRepository,
                restaurantRepository,
                authService,
                rateLimitService,
                clock
        );

        restaurantId = UUID.randomUUID();
        ownerId = UUID.randomUUID();
        publishedRestaurant = new Restaurant();
        publishedRestaurant.setId(restaurantId);
        publishedRestaurant.setOwnerId(ownerId);
        publishedRestaurant.setStatus(RestaurantStatus.PUBLISHED);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("ContactRequest model and enum cover all getters and setters")
    void contactModelCoverage() {
        assertEquals(2, ContactRequestStatus.values().length);
        assertEquals(ContactRequestStatus.HANDLED, ContactRequestStatus.valueOf("HANDLED"));

        Instant now = Instant.now(clock);
        ContactRequest cr = new ContactRequest();
        cr.setId(UUID.randomUUID());
        cr.setRestaurantId(restaurantId);
        cr.setName("Азамат");
        cr.setPhone("+996555112233");
        cr.setEmail("a@example.kg");
        cr.setMessage("Вопрос");
        cr.setSource(BookingSource.TELEGRAM);
        cr.setTelegramUserId(555L);
        cr.setStatus(ContactRequestStatus.HANDLED);
        cr.setConsentVersion("1.0");
        cr.setCreatedAt(now);
        cr.setHandledAt(now);

        assertEquals(555L, cr.getTelegramUserId());
        assertEquals("1.0", cr.getConsentVersion());
        assertEquals("a@example.kg", cr.getEmail());
        assertEquals(now, cr.getHandledAt());
    }

    @Test
    @DisplayName("createContactRequest saves WEB and TELEGRAM requests and validates consent, phone/email, and restaurant status")
    void createContactRequestAllBranches() {
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(contactRequestRepository.save(any(ContactRequest.class))).thenAnswer(inv -> {
            ContactRequest cr = inv.getArgument(0);
            cr.setId(UUID.randomUUID());
            return cr;
        });

        // WEB via 6-arg constructor
        ContactRequestService.ContactRequestDto webDto = contactRequestService.createContactRequest(
                restaurantId,
                new ContactRequestService.CreateContactRequestCmd("Азамат", "+996555112233", null, "Здравствуйте", true, "1.0"),
                "IP:127.0.0.1"
        );
        assertEquals("NEW", webDto.status());
        assertEquals("WEB", webDto.source());

        // TELEGRAM via 8-arg constructor with email and blank consentVersion
        ContactRequestService.ContactRequestDto tgDto = contactRequestService.createContactRequest(
                restaurantId,
                new ContactRequestService.CreateContactRequestCmd("Aidana", null, "aidana@example.kg", "Hello", null, 777L, true, ""),
                "TG:777"
        );
        assertEquals("aidana@example.kg", tgDto.email());

        // Consent false -> CONSENT_REQUIRED
        assertEquals(ErrorCode.CONSENT_REQUIRED, assertThrows(DomainException.class, () ->
                contactRequestService.createContactRequest(
                        restaurantId,
                        new ContactRequestService.CreateContactRequestCmd("Азамат", "+996555112233", null, "Вопрос", false, "1.0"),
                        "IP:127.0.0.2"
                )).getErrorCode());

        // Missing both phone and email in RU and EN locales
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ru"));
        DomainException ruEx = assertThrows(DomainException.class, () ->
                contactRequestService.createContactRequest(
                        restaurantId,
                        new ContactRequestService.CreateContactRequestCmd("Азамат", " ", "", "Вопрос", true, "1.0"),
                        "IP:127.0.0.3"
                ));
        assertEquals(ErrorCode.VALIDATION_FAILED, ruEx.getErrorCode());
        assertTrue(ruEx.getFieldErrors().get("phone").contains("Укажите"));

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        DomainException enEx = assertThrows(DomainException.class, () ->
                contactRequestService.createContactRequest(
                        restaurantId,
                        new ContactRequestService.CreateContactRequestCmd("Azamat", null, null, "Question", true, "1.0"),
                        "IP:127.0.0.4"
                ));
        assertTrue(enEx.getFieldErrors().get("email").contains("Enter"));

        // Non-published restaurant -> NOT_FOUND
        publishedRestaurant.setStatus(RestaurantStatus.DRAFT);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                contactRequestService.createContactRequest(
                        restaurantId,
                        new ContactRequestService.CreateContactRequestCmd("Azamat", "+996555112233", null, "Q", true, "1.0"),
                        "IP:127.0.0.5"
                )).getErrorCode());

        // Missing restaurant -> NOT_FOUND
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                contactRequestService.createContactRequest(
                        restaurantId,
                        new ContactRequestService.CreateContactRequestCmd("Azamat", "+996555112233", null, "Q", true, "1.0"),
                        "IP:127.0.0.6"
                )).getErrorCode());
    }

    @Test
    @DisplayName("listContactRequests sorts NEW before HANDLED for OWNER and MODERATOR, and updateContactRequestStatus enforces tenant isolation")
    void listAndUpdateContactRequests() {
        ContactRequest handledOlder = new ContactRequest();
        handledOlder.setId(UUID.randomUUID());
        handledOlder.setRestaurantId(restaurantId);
        handledOlder.setName("Handled");
        handledOlder.setPhone("+996555000001");
        handledOlder.setMessage("M1");
        handledOlder.setStatus(ContactRequestStatus.HANDLED);
        handledOlder.setCreatedAt(Instant.parse("2026-11-02T05:00:00Z"));

        ContactRequest newRecent = new ContactRequest();
        newRecent.setId(UUID.randomUUID());
        newRecent.setRestaurantId(restaurantId);
        newRecent.setName("New");
        newRecent.setPhone("+996555000002");
        newRecent.setMessage("M2");
        newRecent.setStatus(ContactRequestStatus.NEW);
        newRecent.setCreatedAt(Instant.parse("2026-11-02T04:00:00Z"));

        AppUser moderator = new AppUser();
        moderator.setId(UUID.randomUUID());
        moderator.setRole(UserRole.MODERATOR);

        AppUser owner = new AppUser();
        owner.setId(ownerId);
        owner.setRole(UserRole.OWNER);

        AppUser emptyOwner = new AppUser();
        emptyOwner.setId(UUID.randomUUID());
        emptyOwner.setRole(UserRole.OWNER);

        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(moderator);
        when(contactRequestRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(handledOlder, newRecent));
        var modList = contactRequestService.listContactRequests("mod@tablemint.local");
        assertEquals("NEW", modList.get(0).status());
        assertEquals("HANDLED", modList.get(1).status());

        when(authService.requireActiveUser("empty@tablemint.local")).thenReturn(emptyOwner);
        when(restaurantRepository.findByOwnerId(emptyOwner.getId())).thenReturn(List.of());
        assertTrue(contactRequestService.listContactRequests("empty@tablemint.local").isEmpty());

        when(authService.requireActiveUser("owner@tablemint.local")).thenReturn(owner);
        when(restaurantRepository.findByOwnerId(ownerId)).thenReturn(List.of(publishedRestaurant));
        when(contactRequestRepository.findByRestaurantIdInOrderByCreatedAtDesc(List.of(restaurantId)))
                .thenReturn(List.of(handledOlder, newRecent));
        var ownerList = contactRequestService.listContactRequests("owner@tablemint.local");
        assertEquals("NEW", ownerList.get(0).status());

        // updateContactRequestStatus: HANDLED, revert to NEW, foreign owner 404, missing request 404
        when(contactRequestRepository.findById(newRecent.getId())).thenReturn(Optional.of(newRecent));
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(publishedRestaurant));
        when(contactRequestRepository.save(any(ContactRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        var markedHandled = contactRequestService.updateContactRequestStatus(newRecent.getId(), ContactRequestStatus.HANDLED, "owner@tablemint.local");
        assertEquals("HANDLED", markedHandled.status());
        assertNotNull(markedHandled.handledAt());

        var revertedNew = contactRequestService.updateContactRequestStatus(newRecent.getId(), ContactRequestStatus.NEW, "mod@tablemint.local");
        assertEquals("NEW", revertedNew.status());
        assertNull(revertedNew.handledAt());

        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                contactRequestService.updateContactRequestStatus(newRecent.getId(), ContactRequestStatus.HANDLED, "empty@tablemint.local")
        ).getErrorCode());

        UUID missingId = UUID.randomUUID();
        when(contactRequestRepository.findById(missingId)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                contactRequestService.updateContactRequestStatus(missingId, ContactRequestStatus.HANDLED, "mod@tablemint.local")
        ).getErrorCode());
    }
}
