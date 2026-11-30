package com.tablemint.auth;

import com.tablemint.auth.controller.AuthController;
import com.tablemint.auth.service.AuthService;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.ratelimit.RateLimitService;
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
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceAndControllerTest {

    @Mock private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private RateLimitService rateLimitService;
    private Clock clock;
    private AuthService authService;
    private AuthController authController;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-11-26T12:00:00Z"), ZoneOffset.UTC);
        passwordEncoder = new BCryptPasswordEncoder(4);
        rateLimitService = new RateLimitService(clock);
        authService = new AuthService(userRepository, passwordEncoder, rateLimitService, clock);
        authController = new AuthController(authService, clock);
    }

    @Test
    @DisplayName("register, login (with failed-login rate limiting), getCurrentUser, changePassword, and requireActiveUser cover all branches")
    void authServiceAllBranches() {
        // register: consent required
        assertEquals(ErrorCode.CONSENT_REQUIRED, assertThrows(DomainException.class, () ->
                authService.register(new AuthService.RegisterCmd("a@b.kg", "Password123!", "Name", null, false, "1.0"))
        ).getErrorCode());

        // register: duplicate email
        when(userRepository.existsByEmailIgnoreCase("dup@b.kg")).thenReturn(true);
        assertEquals(ErrorCode.EMAIL_ALREADY_REGISTERED, assertThrows(DomainException.class, () ->
                authService.register(new AuthService.RegisterCmd("DUP@b.kg", "Password123!", "Name", null, true, "1.0"))
        ).getErrorCode());

        // register: happy
        when(userRepository.existsByEmailIgnoreCase("new@b.kg")).thenReturn(false);
        when(userRepository.save(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });
        AuthService.UserDto created = authService.register(
                new AuthService.RegisterCmd(" New@b.kg ", "Password123!", " Aidana ", "+996555111222", true, "1.0")
        );
        assertEquals("new@b.kg", created.email());
        assertEquals(UserRole.CUSTOMER, created.role());

        // login: valid user, disabled user, and 5 failed attempts -> RATE_LIMITED
        AppUser activeUser = new AppUser();
        activeUser.setId(UUID.randomUUID());
        activeUser.setEmail("user@b.kg");
        activeUser.setPasswordHash(passwordEncoder.encode("SecretPass123!"));
        activeUser.setDisplayName("User");
        activeUser.setRole(UserRole.OWNER);
        activeUser.setStatus(UserStatus.ACTIVE);
        activeUser.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("user@b.kg")).thenReturn(Optional.of(activeUser));
        AuthService.UserDto loggedIn = authService.login("user@b.kg", "SecretPass123!", "10.0.0.1");
        assertTrue(loggedIn.mustChangePassword());

        // requireActiveUser blocks mustChangePassword with PASSWORD_CHANGE_REQUIRED
        assertEquals(ErrorCode.PASSWORD_CHANGE_REQUIRED, assertThrows(DomainException.class, () ->
                authService.requireActiveUser("user@b.kg")).getErrorCode());

        // changePassword: wrong current password -> CURRENT_PASSWORD_INVALID; right password clears mustChangePassword
        assertEquals(ErrorCode.CURRENT_PASSWORD_INVALID, assertThrows(DomainException.class, () ->
                authService.changePassword("user@b.kg", "WrongOld!", "NewSecretPass123!")).getErrorCode());

        authService.changePassword("user@b.kg", "SecretPass123!", "NewSecretPass123!");
        assertFalse(activeUser.isMustChangePassword());
        assertEquals(activeUser.getId(), authService.requireActiveUser("user@b.kg").getId());
        assertEquals("user@b.kg", authService.getCurrentUser("user@b.kg").email());

        // Disabled user checks
        activeUser.setStatus(UserStatus.DISABLED);
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                authService.login("user@b.kg", "NewSecretPass123!", "10.0.0.1")).getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                authService.getCurrentUser("user@b.kg")).getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                authService.changePassword("user@b.kg", "NewSecretPass123!", "AnotherPass123!")).getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                authService.requireActiveUser("user@b.kg")).getErrorCode());

        // Blank/unknown email checks
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                authService.getCurrentUser(" ")).getErrorCode());
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                authService.changePassword("", "a", "b")).getErrorCode());
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                authService.requireActiveUser(null)).getErrorCode());

        // 5 failed logins on IP -> 6th blocked with RATE_LIMITED
        when(userRepository.findByEmailIgnoreCase("unknown@b.kg")).thenReturn(Optional.empty());
        for (int i = 0; i < 5; i++) {
            assertEquals(ErrorCode.INVALID_CREDENTIALS, assertThrows(DomainException.class, () ->
                    authService.login("unknown@b.kg", "bad", "10.0.0.99")).getErrorCode());
        }
        assertEquals(ErrorCode.RATE_LIMITED, assertThrows(DomainException.class, () ->
                authService.login("unknown@b.kg", "bad", "10.0.0.99")).getErrorCode());
    }

    @Test
    @DisplayName("AuthController establishes session attributes and handles logout/me/password")
    void authControllerAllEndpoints() {
        AppUser u = new AppUser();
        u.setId(UUID.randomUUID());
        u.setEmail("cust@b.kg");
        u.setPasswordHash(passwordEncoder.encode("Password123!"));
        u.setDisplayName("Cust");
        u.setRole(UserRole.CUSTOMER);
        u.setStatus(UserStatus.ACTIVE);

        when(userRepository.existsByEmailIgnoreCase("cust@b.kg")).thenReturn(false);
        when(userRepository.save(any(AppUser.class))).thenReturn(u);
        when(userRepository.findByEmailIgnoreCase("cust@b.kg")).thenReturn(Optional.of(u));

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("127.0.0.1");

        var regRes = authController.register(
                new AuthController.RegisterRequest("cust@b.kg", "Password123!", "Cust", null, true, "1.0"),
                req
        );
        assertEquals(HttpStatus.CREATED, regRes.getStatusCode());
        assertNotNull(req.getSession(false));

        var loginRes = authController.login(new AuthController.LoginRequest("cust@b.kg", "Password123!"), req);
        assertEquals(HttpStatus.OK, loginRes.getStatusCode());

        var auth = new UsernamePasswordAuthenticationToken("cust@b.kg", null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        assertEquals("cust@b.kg", authController.me(auth).getBody().email());
        assertEquals(HttpStatus.NO_CONTENT, authController.changePassword(
                new AuthController.ChangePasswordRequest("Password123!", "NewPassword123!"), auth
        ).getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT, authController.logout(req, auth).getStatusCode());

        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () -> authController.me(null)).getErrorCode());
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () -> authController.logout(req, null)).getErrorCode());
        assertEquals(ErrorCode.UNAUTHENTICATED, assertThrows(DomainException.class, () ->
                authController.changePassword(new AuthController.ChangePasswordRequest("a", "b1234567890"), null)).getErrorCode());
    }
}
