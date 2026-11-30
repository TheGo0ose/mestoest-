package com.tablemint.user.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.auth.service.AuthService.UserDto;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.model.UserStatus;
import com.tablemint.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class UserAdminService {

    private static final Logger log = LoggerFactory.getLogger(UserAdminService.class);
    private static final String TEMP_PASS_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final Clock clock;
    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    @Autowired
    public UserAdminService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthService authService,
            Clock clock,
            @Autowired(required = false) FindByIndexNameSessionRepository<? extends Session> sessionRepository
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.clock = clock;
        this.sessionRepository = sessionRepository;
    }

    public UserAdminService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthService authService,
            Clock clock
    ) {
        this(userRepository, passwordEncoder, authService, clock, null);
    }

    public record UserPageDto(List<UserDto> items, int page, int size, long totalItems) {}

    public record CreateOwnerCmd(String email, String displayName, String phone, String locale) {}

    public record CreateOwnerResponse(UserDto user, String temporaryPassword, String tempPassword) {}

    @Transactional(readOnly = true)
    public UserPageDto listUsers(String query, UserRole role, UserStatus status, int page, int size, String currentUserEmail) {
        authService.requireActiveUser(currentUserEmail);
        int boundedSize = Math.min(Math.max(size, 1), 100);
        String trimmedQuery = (query != null && !query.isBlank()) ? query.trim() : null;
        Page<AppUser> result = userRepository.searchUsers(trimmedQuery, role, status, PageRequest.of(Math.max(page, 0), boundedSize));
        List<UserDto> items = result.getContent().stream()
                .map(UserDto::fromEntity)
                .toList();
        return new UserPageDto(items, result.getNumber(), result.getSize(), result.getTotalElements());
    }

    @Transactional
    public CreateOwnerResponse createOwner(CreateOwnerCmd cmd, String currentUserEmail) {
        authService.requireActiveUser(currentUserEmail);

        String normalizedEmail = cmd.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DomainException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }

        String temporaryPassword = generateTemporaryPassword();
        Instant now = Instant.now(clock);
        String resolvedLocale = "en".equalsIgnoreCase(cmd.locale()) ? "en" : "ru";

        AppUser owner = new AppUser();
        owner.setEmail(normalizedEmail);
        owner.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        owner.setDisplayName(cmd.displayName().trim());
        owner.setPhone(cmd.phone());
        owner.setRole(UserRole.OWNER);
        owner.setLocale(resolvedLocale);
        owner.setStatus(UserStatus.ACTIVE);
        owner.setMustChangePassword(true);
        owner.setConsentVersion("1.0");
        owner.setConsentAt(now);
        owner.setCreatedAt(now);
        owner.setUpdatedAt(now);

        AppUser saved = userRepository.save(owner);
        log.info("Created owner userId={}", saved.getId());
        return new CreateOwnerResponse(UserDto.fromEntity(saved), temporaryPassword, temporaryPassword);
    }

    @Transactional
    public UserDto updateUserStatus(UUID userId, UserStatus status, String currentUserEmail) {
        AppUser moderator = authService.requireActiveUser(currentUserEmail);

        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND));

        if (status == UserStatus.DISABLED && user.getId().equals(moderator.getId())) {
            throw new DomainException(ErrorCode.FORBIDDEN);
        }

        user.setStatus(status);
        user.setUpdatedAt(Instant.now(clock));
        AppUser saved = userRepository.save(user);

        if (status == UserStatus.DISABLED && sessionRepository != null) {
            Map<String, ? extends Session> sessions = sessionRepository.findByPrincipalName(saved.getEmail());
            if (sessions != null) {
                for (String sessionId : sessions.keySet()) {
                    sessionRepository.deleteById(sessionId);
                }
            }
        }

        log.info("Updated userId={} status={}", saved.getId(), status);
        return UserDto.fromEntity(saved);
    }

    public static String generateTemporaryPassword() {
        StringBuilder sb = new StringBuilder("Tm!");
        for (int i = 0; i < 10; i++) {
            sb.append(TEMP_PASS_CHARS.charAt(RANDOM.nextInt(TEMP_PASS_CHARS.length())));
        }
        return sb.toString();
    }
}
