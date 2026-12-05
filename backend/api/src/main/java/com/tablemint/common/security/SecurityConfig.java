package com.tablemint.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tablemint.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final BotAuthenticationFilter botAuthenticationFilter;
    private final SessionPolicyFilter sessionPolicyFilter;
    private final MessageSource messageSource;
    private final ObjectMapper objectMapper;

    @Value("${app.cors-allowed-origins:http://localhost:3000,http://127.0.0.1:3000}")
    private String corsAllowedOrigins;

    public SecurityConfig(
            BotAuthenticationFilter botAuthenticationFilter,
            SessionPolicyFilter sessionPolicyFilter,
            MessageSource messageSource,
            ObjectMapper objectMapper
    ) {
        this.botAuthenticationFilter = botAuthenticationFilter;
        this.sessionPolicyFilter = sessionPolicyFilter;
        this.messageSource = messageSource;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(request -> {
                            String method = request.getMethod();
                            if ("GET".equals(method) || "HEAD".equals(method) || "TRACE".equals(method) || "OPTIONS".equals(method)) {
                                return false;
                            }
                            String uri = request.getRequestURI();
                            if (uri.startsWith("/guest/") || uri.startsWith("/api/v1/guest/") || uri.startsWith("/assistant/") || uri.startsWith("/api/v1/assistant/") || uri.startsWith("/actuator/")) {
                                return false;
                            }
                            // Stateless Bearer token calls from Telegram Bot bypass cookie CSRF
                            String authHeader = request.getHeader("Authorization");
                            return authHeader == null || !authHeader.startsWith("Bearer ");
                        })
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            ErrorCode code = ErrorCode.UNAUTHENTICATED;
                            Locale locale = resolveLocale();
                            String title = messageSource.getMessage(code.name() + ".title", null, "Please sign in to continue.", locale);
                            writeProblemJson(response, code, title);
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            ErrorCode code = ErrorCode.FORBIDDEN;
                            Locale locale = resolveLocale();
                            String title = messageSource.getMessage(code.name() + ".title", null, "Access Denied", locale);
                            writeProblemJson(response, code, title);
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/", "/index.html", "/login", "/login.html", "/favicon.ico").permitAll()
                        .requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login", "/api/v1/auth/register", "/api/v1/auth/login").anonymous()
                        .requestMatchers(HttpMethod.GET, "/restaurants/**", "/api/v1/restaurants/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/restaurants/*/contact-requests", "/api/v1/restaurants/*/contact-requests").permitAll()
                        .requestMatchers(HttpMethod.POST, "/assistant/chat", "/api/v1/assistant/chat").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()

                        // Telegram Bot endpoints
                        .requestMatchers("/guest/**", "/api/v1/guest/**").hasRole("BOT")

                        // Moderator only endpoints
                        .requestMatchers("/admin/users/**", "/admin/owners/**", "/api/v1/admin/users/**", "/api/v1/admin/owners/**").hasRole("MODERATOR")
                        .requestMatchers(HttpMethod.POST, "/admin/restaurants", "/api/v1/admin/restaurants").hasRole("MODERATOR")

                        // Admin / Owner endpoints
                        .requestMatchers("/admin/**", "/api/v1/admin/**").hasAnyRole("OWNER", "MODERATOR")

                        // Customer-only booking endpoints
                        .requestMatchers(HttpMethod.POST, "/bookings", "/api/v1/bookings").hasRole("CUSTOMER")
                        .requestMatchers("/me/**", "/api/v1/me/**").hasRole("CUSTOMER")

                        // Shared booking detail / cancel / reschedule endpoints
                        .requestMatchers("/bookings/**", "/api/v1/bookings/**").hasAnyRole("CUSTOMER", "OWNER", "MODERATOR")

                        // Authenticated human users for auth details (excludes ROLE_BOT)
                        .requestMatchers("/auth/me", "/auth/logout", "/auth/password", "/api/v1/auth/me", "/api/v1/auth/logout", "/api/v1/auth/password").hasAnyRole("CUSTOMER", "OWNER", "MODERATOR")

                        .anyRequest().authenticated()
                )
                .addFilterBefore(botAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(sessionPolicyFilter, CsrfFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-XSRF-TOKEN", "Idempotency-Key", "Accept-Language", "Cookie"));
        config.setExposedHeaders(List.of("Idempotent-Replayed", "Retry-After", "Set-Cookie"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private Locale resolveLocale() {
        Locale locale = LocaleContextHolder.getLocale();
        if (locale == null || (!"en".equalsIgnoreCase(locale.getLanguage()) && !"ru".equalsIgnoreCase(locale.getLanguage()))) {
            return Locale.forLanguageTag("ru");
        }
        return locale;
    }

    private void writeProblemJson(jakarta.servlet.http.HttpServletResponse response, ErrorCode code, String title) throws java.io.IOException {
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

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
