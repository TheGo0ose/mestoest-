package com.tablemint.assistant.controller;

import com.tablemint.assistant.service.AssistantService;
import com.tablemint.assistant.service.AssistantService.AssistantChatResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Locale;

@RestController
@RequestMapping({"/assistant", "/api/v1/assistant"})
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    public record AssistantChatRequest(
            @NotBlank @Size(max = 1000) String message,
            LocalDate date,
            @Min(1) @Max(50) Integer partySize,
            String locale,
            Long telegramUserId
    ) {}

    @PostMapping("/chat")
    public ResponseEntity<AssistantChatResponse> chat(
            @Valid @RequestBody AssistantChatRequest req,
            HttpServletRequest httpRequest,
            Authentication authentication
    ) {
        boolean isBot = authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_BOT"::equals);

        String clientKey = (isBot && req.telegramUserId() != null)
                ? "TG:" + req.telegramUserId()
                : "IP:" + httpRequest.getRemoteAddr();

        String resolvedLocale = resolveLocale(req.locale());
        AssistantChatResponse response = assistantService.chat(
                req.message(),
                req.date(),
                req.partySize(),
                resolvedLocale,
                clientKey
        );
        return ResponseEntity.ok(response);
    }

    private String resolveLocale(String requested) {
        if (requested != null && !requested.isBlank()) {
            return "en".equalsIgnoreCase(requested.trim()) ? "en" : "ru";
        }
        Locale ctx = LocaleContextHolder.getLocale();
        return (ctx != null && "en".equalsIgnoreCase(ctx.getLanguage())) ? "en" : "ru";
    }
}
