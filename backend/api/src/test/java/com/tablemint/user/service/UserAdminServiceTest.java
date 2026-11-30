package com.tablemint.user.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.model.UserStatus;
import com.tablemint.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private AuthService authService;
    @Mock private FindByIndexNameSessionRepository<Session> sessionRepository;
    @Mock private Session mockSession;

    private UserAdminService userAdminService;
    private AppUser moderator;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-26T12:00:00Z"), ZoneOffset.UTC);
        userAdminService = new UserAdminService(
                userRepository,
                new BCryptPasswordEncoder(4),
                authService,
                clock,
                sessionRepository
        );

        moderator = new AppUser();
        moderator.setId(UUID.randomUUID());
        moderator.setEmail("mod@tablemint.local");
        moderator.setRole(UserRole.MODERATOR);
        moderator.setStatus(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("UserAdminService lists users, creates OWNER with temporary password, prevents self-disable, and terminates active sessions on DISABLED")
    void userAdminAllBranches() {
        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(moderator);
        when(userRepository.searchUsers(eq("owner"), eq(UserRole.OWNER), isNull(), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(moderator), PageRequest.of(0, 20), 1));

        var page = userAdminService.listUsers(" owner ", UserRole.OWNER, null, 0, 20, "mod@tablemint.local");
        assertEquals(1, page.totalItems());

        // createOwner: duplicate & happy
        when(userRepository.existsByEmailIgnoreCase("dup@tablemint.local")).thenReturn(true);
        assertEquals(ErrorCode.EMAIL_ALREADY_REGISTERED, assertThrows(DomainException.class, () ->
                userAdminService.createOwner(new UserAdminService.CreateOwnerCmd("dup@tablemint.local", "Dup", null, "ru"), "mod@tablemint.local")
        ).getErrorCode());

        when(userRepository.existsByEmailIgnoreCase("owner1@tablemint.local")).thenReturn(false);
        when(userRepository.save(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            if (u.getId() == null) u.setId(UUID.randomUUID());
            return u;
        });

        var createdOwner = userAdminService.createOwner(
                new UserAdminService.CreateOwnerCmd("Owner1@tablemint.local", "Owner One", "+996555", "en"),
                "mod@tablemint.local"
        );
        assertTrue(createdOwner.user().mustChangePassword());
        assertEquals("en", createdOwner.user().locale());
        assertTrue(createdOwner.temporaryPassword().startsWith("Tm!"));
        assertEquals(createdOwner.temporaryPassword(), createdOwner.tempPassword());

        // Self-disable prevented with FORBIDDEN
        when(userRepository.findById(moderator.getId())).thenReturn(Optional.of(moderator));
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                userAdminService.updateUserStatus(moderator.getId(), UserStatus.DISABLED, "mod@tablemint.local")
        ).getErrorCode());

        // Disabling another user invalidates their active sessions in Spring Session repository
        UUID targetId = UUID.randomUUID();
        AppUser target = new AppUser();
        target.setId(targetId);
        target.setEmail("target@tablemint.local");
        target.setDisplayName("Target");
        target.setRole(UserRole.CUSTOMER);
        target.setStatus(UserStatus.ACTIVE);

        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(sessionRepository.findByPrincipalName("target@tablemint.local"))
                .thenReturn(Map.of("sess-1", mockSession, "sess-2", mockSession));

        var disabledDto = userAdminService.updateUserStatus(targetId, UserStatus.DISABLED, "mod@tablemint.local");
        assertEquals(UserStatus.DISABLED, disabledDto.status());
        verify(sessionRepository).deleteById("sess-1");
        verify(sessionRepository).deleteById("sess-2");
    }
}
