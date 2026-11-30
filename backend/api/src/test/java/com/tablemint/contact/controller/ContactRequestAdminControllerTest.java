package com.tablemint.contact.controller;

import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.contact.model.ContactRequestStatus;
import com.tablemint.contact.service.ContactRequestService;
import com.tablemint.contact.service.ContactRequestService.ContactRequestDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContactRequestAdminControllerTest {

    @Mock private ContactRequestService contactRequestService;
    private ContactRequestAdminController controller;
    private Authentication ownerAuth;

    @BeforeEach
    void setUp() {
        controller = new ContactRequestAdminController(contactRequestService);
        ownerAuth = new UsernamePasswordAuthenticationToken(
                "owner@tablemint.local",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_OWNER"))
        );
    }

    @Test
    @DisplayName("ContactRequestAdminController covers list, update, and null authentication guard")
    void controllerCoverage() {
        UUID id = UUID.randomUUID();
        ContactRequestDto dto = new ContactRequestDto(
                id, id, "Guest", "+996555123456", null, "Msg", "WEB", "HANDLED", Instant.now(), Instant.now()
        );

        when(contactRequestService.listContactRequests("owner@tablemint.local")).thenReturn(List.of(dto));
        assertEquals(1, controller.listContactRequests(ownerAuth).getBody().size());

        when(contactRequestService.updateContactRequestStatus(id, ContactRequestStatus.HANDLED, "owner@tablemint.local"))
                .thenReturn(dto);
        var updated = controller.updateContactRequest(id, new ContactRequestAdminController.UpdateContactRequestBody(ContactRequestStatus.HANDLED), ownerAuth);
        assertEquals("HANDLED", updated.getBody().status());

        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class,
                () -> controller.listContactRequests(null)).getErrorCode());
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class,
                () -> controller.updateContactRequest(id, new ContactRequestAdminController.UpdateContactRequestBody(ContactRequestStatus.HANDLED), null)).getErrorCode());
    }
}
