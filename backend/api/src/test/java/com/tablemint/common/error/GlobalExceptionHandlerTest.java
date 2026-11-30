package com.tablemint.common.error;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler exceptionHandler;

    @BeforeEach
    void setUp() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("messages");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setFallbackToSystemLocale(false);
        messageSource.setDefaultLocale(Locale.forLanguageTag("ru"));
        exceptionHandler = new GlobalExceptionHandler(messageSource);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("DomainException maps to RFC 9457 ProblemDetail in RU and EN, including Retry-After on RATE_LIMITED and fieldErrors")
    void shouldHandleDomainExceptionsInBothLocales() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ru"));
        ResponseEntity<Map<String, Object>> ruConflict = exceptionHandler.handleDomainException(
                new DomainException(ErrorCode.BOOKING_NO_AVAILABILITY)
        );
        assertEquals(HttpStatus.CONFLICT, ruConflict.getStatusCode());
        assertEquals("BOOKING_NO_AVAILABILITY", ruConflict.getBody().get("code"));
        assertEquals("На это время нет свободных столиков. Выберите другое время.", ruConflict.getBody().get("title"));

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        ResponseEntity<Map<String, Object>> enRateLimit = exceptionHandler.handleDomainException(
                new DomainException(ErrorCode.RATE_LIMITED, 45L)
        );
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, enRateLimit.getStatusCode());
        assertEquals("45", enRateLimit.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertEquals("Too many attempts. Please try again in 45 seconds.", enRateLimit.getBody().get("title"));

        ResponseEntity<Map<String, Object>> withFields = exceptionHandler.handleDomainException(
                DomainException.withFieldErrors(ErrorCode.VALIDATION_FAILED, Map.of("guestPhone", "Invalid E.164"))
        );
        assertEquals(Map.of("guestPhone", "Invalid E.164"), withFields.getBody().get("fieldErrors"));
    }

    @Test
    @DisplayName("GlobalExceptionHandler maps PostgreSQL exclusion 23P01, unique email 23505, 400, 401, 403, 404, 405, and 500")
    void shouldHandleInfrastructureAndFrameworkExceptions() {
        // PostgreSQL GIST exclusion 23P01 -> 409 BOOKING_NO_AVAILABILITY
        DataIntegrityViolationException overlapEx = new DataIntegrityViolationException(
                "overlap", new SQLException("conflicting key value violates exclusion constraint \"booking_no_overlap\"", "23P01")
        );
        var overlapRes = exceptionHandler.handleDataIntegrity(overlapEx);
        assertEquals(HttpStatus.CONFLICT, overlapRes.getStatusCode());
        assertEquals("BOOKING_NO_AVAILABILITY", overlapRes.getBody().get("code"));

        // PostgreSQL unique email 23505 -> 409 EMAIL_ALREADY_REGISTERED
        DataIntegrityViolationException emailEx = new DataIntegrityViolationException(
                "dup", new SQLException("duplicate key value violates unique constraint \"idx_app_user_email_lower\"", "23505")
        );
        var emailRes = exceptionHandler.handleDataIntegrity(emailEx);
        assertEquals(HttpStatus.CONFLICT, emailRes.getStatusCode());
        assertEquals("EMAIL_ALREADY_REGISTERED", emailRes.getBody().get("code"));

        // Generic DB error -> 500 INTERNAL_ERROR
        var genericDb = exceptionHandler.handleDataIntegrity(new DataIntegrityViolationException("other"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, genericDb.getStatusCode());

        // 400, 401, 403, 404, 405
        assertEquals(HttpStatus.BAD_REQUEST,
                exceptionHandler.handleBadRequestExceptions(new MissingServletRequestParameterException("date", "LocalDate")).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED,
                exceptionHandler.handleAuthenticationException(new BadCredentialsException("bad")).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                exceptionHandler.handleAccessDenied(new AccessDeniedException("denied")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,
                exceptionHandler.handleNoResourceFound(new NoResourceFoundException(HttpMethod.GET, "/missing")).getStatusCode());
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED,
                exceptionHandler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("DELETE")).getStatusCode());
    }
}
