package com.tablemint.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Component
public class SessionPolicyFilter extends OncePerRequestFilter {

    public static final String SESSION_CREATED_AT_ATTR = "TM_SESSION_CREATED_AT";
    public static final Duration ABSOLUTE_SESSION_TTL = Duration.ofDays(7);

    private final Clock clock;
    private final MessageSource messageSource;
    private final ObjectMapper objectMapper;

    public SessionPolicyFilter(Clock clock, MessageSource messageSource, ObjectMapper objectMapper) {
        this.clock = clock;
        this.messageSource = messageSource;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        // Eagerly materialize deferred CSRF token so XSRF-TOKEN cookie is sent to Web clients
        CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (csrfToken != null) {
            csrfToken.getToken();
        }

        HttpSession session = request.getSession(false);
        if (session != null) {
            Object createdAttr = session.getAttribute(SESSION_CREATED_AT_ATTR);
            if (createdAttr instanceof Long createdEpochMs) {
                Instant createdAt = Instant.ofEpochMilli(createdEpochMs);
                if (Instant.now(clock).isAfter(createdAt.plus(ABSOLUTE_SESSION_TTL))) {
                    session.invalidate();
                    SecurityContextHolder.clearContext();
                    writeUnauthenticated(response);
                    return;
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private void writeUnauthenticated(HttpServletResponse response) throws IOException {
        ErrorCode code = ErrorCode.UNAUTHENTICATED;
        Locale locale = LocaleContextHolder.getLocale();
        if (locale == null || (!"en".equalsIgnoreCase(locale.getLanguage()) && !"ru".equalsIgnoreCase(locale.getLanguage()))) {
            locale = Locale.forLanguageTag("ru");
        }
        String title = messageSource.getMessage(code.name() + ".title", null, "Please sign in to continue.", locale);
        response.setStatus(code.getHttpStatus().value());
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("status", code.getHttpStatus().value());
        body.put("code", code.name());
        body.put("title", title);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
