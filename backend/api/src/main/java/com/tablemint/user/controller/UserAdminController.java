package com.tablemint.user.controller;

import com.tablemint.auth.service.AuthService.UserDto;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.model.UserStatus;
import com.tablemint.user.service.UserAdminService;
import com.tablemint.user.service.UserAdminService.CreateOwnerResponse;
import com.tablemint.user.service.UserAdminService.UserPageDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping({"/admin", "/api/v1/admin"})
@PreAuthorize("hasRole('MODERATOR')")
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    public record CreateOwnerRequest(
            @NotBlank @Email String email,
            @NotBlank String displayName,
            String phone,
            String locale
    ) {}

    public record UpdateUserRequest(
            @NotNull UserStatus status
    ) {}

    @GetMapping("/users")
    public ResponseEntity<UserPageDto> listUsers(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UserRole role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size,
            Authentication authentication
    ) {
        String search = (query != null && !query.isBlank()) ? query : q;
        return ResponseEntity.ok(
                userAdminService.listUsers(search, role, status, page, size, requireUserEmail(authentication))
        );
    }

    @PostMapping("/owners")
    public ResponseEntity<CreateOwnerResponse> createOwner(
            @Valid @RequestBody CreateOwnerRequest req,
            Authentication authentication
    ) {
        CreateOwnerResponse response = userAdminService.createOwner(
                new UserAdminService.CreateOwnerCmd(req.email(), req.displayName(), req.phone(), req.locale()),
                requireUserEmail(authentication)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/users/{userId}")
    public ResponseEntity<UserDto> updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRequest req,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                userAdminService.updateUserStatus(userId, req.status(), requireUserEmail(authentication))
        );
    }

    private String requireUserEmail(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new DomainException(ErrorCode.UNAUTHENTICATED);
        }
        return authentication.getName();
    }
}
