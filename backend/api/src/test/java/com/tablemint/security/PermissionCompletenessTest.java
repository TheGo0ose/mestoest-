package com.tablemint.security;

import com.tablemint.assistant.controller.AssistantController;
import com.tablemint.assistant.service.AssistantService;
import com.tablemint.assistant.service.AssistantService.AssistantChatResponse;
import com.tablemint.auth.controller.AuthController;
import com.tablemint.auth.service.AuthService;
import com.tablemint.auth.service.AuthService.UserDto;
import com.tablemint.booking.controller.BookingController;
import com.tablemint.booking.controller.GuestBookingController;
import com.tablemint.booking.service.BookingService;
import com.tablemint.booking.service.BookingService.BookingDto;
import com.tablemint.booking.service.BookingService.BookingPageDto;
import com.tablemint.booking.service.BookingService.BookingResult;
import com.tablemint.common.config.ClockConfig;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.common.error.GlobalExceptionHandler;
import com.tablemint.common.security.BotAuthenticationFilter;
import com.tablemint.common.security.SecurityConfig;
import com.tablemint.common.security.SessionPolicyFilter;
import com.tablemint.contact.controller.ContactRequestAdminController;
import com.tablemint.contact.service.ContactRequestService;
import com.tablemint.contact.service.ContactRequestService.ContactRequestDto;
import com.tablemint.menu.controller.MenuController;
import com.tablemint.menu.service.MenuService;
import com.tablemint.menu.service.MenuService.ManagedMenuDto;
import com.tablemint.menu.service.MenuService.MenuItemDto;
import com.tablemint.menu.service.MenuService.MenuSectionDto;
import com.tablemint.restaurant.controller.RestaurantAdminController;
import com.tablemint.restaurant.controller.RestaurantCatalogController;
import com.tablemint.restaurant.service.AvailabilityService;
import com.tablemint.restaurant.service.AvailabilityService.AvailabilityResponse;
import com.tablemint.restaurant.service.RestaurantAdminService;
import com.tablemint.restaurant.service.RestaurantAdminService.DiningTableDto;
import com.tablemint.restaurant.service.RestaurantAdminService.ManagedRestaurantDto;
import com.tablemint.restaurant.service.RestaurantCatalogService;
import com.tablemint.restaurant.service.RestaurantCatalogService.PublicMenuDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.RestaurantDetailDto;
import com.tablemint.restaurant.service.RestaurantCatalogService.RestaurantPageDto;
import com.tablemint.stats.controller.StatsController;
import com.tablemint.stats.service.StatsService;
import com.tablemint.stats.service.StatsService.BookingStatsDto;
import com.tablemint.user.controller.UserAdminController;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.model.UserStatus;
import com.tablemint.user.service.UserAdminService;
import com.tablemint.user.service.UserAdminService.CreateOwnerResponse;
import com.tablemint.user.service.UserAdminService.UserPageDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {
        AuthController.class,
        RestaurantCatalogController.class,
        BookingController.class,
        GuestBookingController.class,
        RestaurantAdminController.class,
        MenuController.class,
        ContactRequestAdminController.class,
        StatsController.class,
        UserAdminController.class,
        AssistantController.class
})
@Import({
        SecurityConfig.class,
        BotAuthenticationFilter.class,
        SessionPolicyFilter.class,
        GlobalExceptionHandler.class,
        ClockConfig.class
})
@TestPropertySource(properties = {
        "app.bot-service-token=test-bot-token-secret-must-be-min-32-chars-long"
})
class PermissionCompletenessTest {

    private static final String BOT_TOKEN = "test-bot-token-secret-must-be-min-32-chars-long";
    private static final List<String> ALL_ACTORS = List.of("ANONYMOUS", "CUSTOMER", "OWNER", "MODERATOR", "BOT");
    private static final UUID SAMPLE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AuthService authService;
    @MockitoBean private BookingService bookingService;
    @MockitoBean private RestaurantCatalogService catalogService;
    @MockitoBean private AvailabilityService availabilityService;
    @MockitoBean private ContactRequestService contactRequestService;
    @MockitoBean private RestaurantAdminService restaurantAdminService;
    @MockitoBean private MenuService menuService;
    @MockitoBean private StatsService statsService;
    @MockitoBean private UserAdminService userAdminService;
    @MockitoBean private AssistantService assistantService;

    record EndpointProbe(HttpMethod method, String uri, String jsonBody, Map<String, String> headers) {
        static EndpointProbe of(HttpMethod method, String uri, String jsonBody) {
            return new EndpointProbe(method, uri, jsonBody, Map.of());
        }
        static EndpointProbe withIdem(HttpMethod method, String uri, String jsonBody) {
            return new EndpointProbe(method, uri, jsonBody, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        }
    }

    record OpenApiOperation(String operationId, HttpMethod method, String path, List<String> xAccess) {}

    @BeforeEach
    void stubHappyPaths() {
        UserDto sampleUser = new UserDto(SAMPLE_ID, "user@tablemint.local", "User", "+996555000001", UserRole.CUSTOMER, "ru", UserStatus.ACTIVE, false);
        when(authService.register(any())).thenReturn(sampleUser);
        when(authService.login(anyString(), anyString(), anyString())).thenReturn(sampleUser);
        when(authService.getCurrentUser(anyString())).thenReturn(sampleUser);

        RestaurantDetailDto detailDto = new RestaurantDetailDto(
                SAMPLE_ID, "Arzu", "Бишкек", "Desc", "About", "Addr", "+996555111222", null,
                "Asia/Bishkek", 90, 30, List.of(), List.of()
        );
        when(catalogService.listRestaurants(any(), anyInt(), anyInt()))
                .thenReturn(new RestaurantPageDto(List.of(detailDto), 0, 20, 1));
        when(catalogService.getRestaurant(any())).thenReturn(detailDto);
        when(catalogService.getMenu(any())).thenReturn(new PublicMenuDto(List.of()));
        when(availabilityService.getAvailability(any(), any(), anyInt()))
                .thenReturn(new AvailabilityResponse(LocalDate.of(2026, 11, 27), 2, List.of()));
        when(contactRequestService.createContactRequest(any(), any(), anyString()))
                .thenReturn(new ContactRequestDto(SAMPLE_ID, SAMPLE_ID, "Guest", "+996555123456", null, "Msg", "WEB", "NEW", Instant.now(), null));

        BookingDto bookingDto = new BookingDto(
                SAMPLE_ID, "TM-123456", SAMPLE_ID, SAMPLE_ID, "A1", 2,
                Instant.now(), Instant.now().plusSeconds(3600), "CONFIRMED", "WEB", null, null, Instant.now(), null
        );
        when(bookingService.createCustomerBooking(anyString(), any(), any(), anyInt(), anyBoolean(), anyString(), anyString()))
                .thenReturn(new BookingResult(bookingDto, false));
        when(bookingService.createBooking(any())).thenReturn(new BookingResult(bookingDto, false));
        when(bookingService.listMyBookings(anyString(), anyInt(), anyInt()))
                .thenReturn(new BookingPageDto(List.of(bookingDto), 0, 20, 1));
        when(bookingService.getBooking(any(), anyString())).thenReturn(bookingDto);
        when(bookingService.cancelBooking(any(), anyString())).thenReturn(bookingDto);
        when(bookingService.rescheduleBooking(any(), any(), any(), anyString()))
                .thenReturn(new BookingResult(bookingDto, false));
        when(bookingService.listRestaurantBookings(any(), any(), any(), anyString())).thenReturn(List.of());

        ManagedRestaurantDto managedRestaurant = new ManagedRestaurantDto(
                SAMPLE_ID, SAMPLE_ID, "Owner", "owner@tablemint.local", "Arzu", "Бишкек",
                "Desc", "About", "Addr", "+996555111222", null, "Asia/Bishkek",
                com.tablemint.restaurant.model.RestaurantStatus.PUBLISHED,
                90, 30, 60, 60, Instant.now(), List.of(), List.of()
        );
        when(restaurantAdminService.listManagedRestaurants(anyString())).thenReturn(List.of(managedRestaurant));
        when(restaurantAdminService.createRestaurant(any(), anyString())).thenReturn(managedRestaurant);
        when(restaurantAdminService.getManagedRestaurant(any(), anyString())).thenReturn(managedRestaurant);
        when(restaurantAdminService.updateRestaurant(any(), any(), anyString())).thenReturn(managedRestaurant);
        when(restaurantAdminService.setPublication(any(), any(), anyString())).thenReturn(managedRestaurant);
        when(restaurantAdminService.replaceOpeningHours(any(), any(), anyString())).thenReturn(List.of());
        when(restaurantAdminService.listTables(any(), anyString())).thenReturn(List.of());
        when(restaurantAdminService.createTable(any(), anyString(), anyInt(), any(), anyString()))
                .thenReturn(new DiningTableDto(SAMPLE_ID, "A1", 2, true));
        when(restaurantAdminService.replaceTables(any(), any(), anyString())).thenReturn(List.of());
        when(restaurantAdminService.updateTable(any(), any(), any(), any(), anyString()))
                .thenReturn(new DiningTableDto(SAMPLE_ID, "A1", 4, true));

        when(menuService.getManagedMenu(any(), anyString())).thenReturn(new ManagedMenuDto(List.of()));
        when(menuService.replaceManagedMenu(any(), any(), anyString())).thenReturn(new ManagedMenuDto(List.of()));
        when(menuService.createSection(any(), anyString(), any(), anyString()))
                .thenReturn(new MenuSectionDto(SAMPLE_ID, SAMPLE_ID, "Section", 0));
        when(menuService.updateSection(any(), any(), any(), anyString()))
                .thenReturn(new MenuSectionDto(SAMPLE_ID, SAMPLE_ID, "Section", 1));
        when(menuService.createItem(any(), anyString(), any(), any(), any(), any(), anyString()))
                .thenReturn(new MenuItemDto(SAMPLE_ID, SAMPLE_ID, "Dish", "Desc", "450.00", "450.00", "KGS", true, 0));
        when(menuService.updateItem(any(), any(), any(), any(), any(), any(), anyString()))
                .thenReturn(new MenuItemDto(SAMPLE_ID, SAMPLE_ID, "Dish", "Desc", "500.00", "500.00", "KGS", true, 0));

        when(contactRequestService.listContactRequests(anyString())).thenReturn(List.of());
        when(contactRequestService.updateContactRequestStatus(any(), any(), anyString()))
                .thenReturn(new ContactRequestDto(SAMPLE_ID, SAMPLE_ID, "Guest", "+996555123456", null, "Msg", "WEB", "HANDLED", Instant.now(), Instant.now()));

        when(statsService.getBookingStats(any(), any(), any(), anyString()))
                .thenReturn(new BookingStatsDto(0, 0, 0, 0, 0, new BigDecimal("0.00"), 0, 0, List.of(), List.of(), List.of()));

        when(userAdminService.listUsers(any(), any(), any(), anyInt(), anyInt(), anyString()))
                .thenReturn(new UserPageDto(List.of(sampleUser), 0, 20, 1));
        when(userAdminService.createOwner(any(), anyString()))
                .thenReturn(new CreateOwnerResponse(sampleUser, "TempPass123!", "TempPass123!"));
        when(userAdminService.updateUserStatus(any(), any(), anyString())).thenReturn(sampleUser);
        when(assistantService.chat(anyString(), any(), any(), anyString(), anyString()))
                .thenReturn(new AssistantChatResponse("Recommended", "stub", List.of()));
    }

    @TestFactory
    @DisplayName("B04: Every operationId in contract/openapi.yaml has both allows_* and denies_* tests enforced against x-access")
    List<DynamicTest> everyOpenApiOperationEnforcesExactXAccessMatrix() throws Exception {
        Map<String, OpenApiOperation> contractOps = loadOpenApiOperations();
        Map<String, EndpointProbe> probes = buildProbes();

        assertEquals(contractOps.keySet(), probes.keySet(),
                "Every operationId in contract/openapi.yaml must have a permission probe in PermissionCompletenessTest");

        List<DynamicTest> tests = new ArrayList<>();
        for (OpenApiOperation op : contractOps.values()) {
            assertNotNull(op.xAccess(), "Missing x-access on operationId: " + op.operationId());
            assertFalse(op.xAccess().isEmpty(), "Empty x-access on operationId: " + op.operationId());

            EndpointProbe probe = probes.get(op.operationId());
            int allowsCount = 0;
            int deniesCount = 0;

            for (String actor : ALL_ACTORS) {
                if (op.xAccess().contains(actor)) {
                    allowsCount++;
                    tests.add(DynamicTest.dynamicTest(op.operationId() + "_allows_" + actor.toLowerCase(), () -> {
                        mockMvc.perform(applyActor(buildRequest(probe, true), actor))
                                .andExpect(result -> {
                                    int s = result.getResponse().getStatus();
                                    String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                                    assertTrue(s >= 200 && s < 300,
                                            () -> op.operationId() + " should allow " + actor + " (2xx) but got " + s
                                                    + ": " + body);
                                });
                    }));
                } else {
                    deniesCount++;
                    int expectedStatus = "ANONYMOUS".equals(actor) ? 401 : 403;
                    String expectedCode = "ANONYMOUS".equals(actor) ? "UNAUTHENTICATED" : "FORBIDDEN";
                    tests.add(DynamicTest.dynamicTest(op.operationId() + "_denies_" + actor.toLowerCase(), () -> {
                        mockMvc.perform(applyActor(buildRequest(probe, true), actor))
                                .andExpect(status().is(expectedStatus))
                                .andExpect(jsonPath("$.code").value(expectedCode));
                    }));
                }
            }

            // Public operations where all 5 actors are allowed still require an explicit denies_* test (expired session -> 401)
            if (deniesCount == 0) {
                deniesCount++;
                tests.add(DynamicTest.dynamicTest(op.operationId() + "_denies_expiredSession", () -> {
                    MockHttpSession expiredSession = new MockHttpSession();
                    expiredSession.setAttribute(
                            SessionPolicyFilter.SESSION_CREATED_AT_ATTR,
                            Instant.now().minus(SessionPolicyFilter.ABSOLUTE_SESSION_TTL).minusSeconds(60).toEpochMilli()
                    );
                    mockMvc.perform(buildRequest(probe, true).session(expiredSession))
                            .andExpect(status().isUnauthorized())
                            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
                }));
            }

            assertTrue(allowsCount > 0, "Missing allows test for " + op.operationId());
            assertTrue(deniesCount > 0, "Missing denies test for " + op.operationId());
        }

        return tests;
    }

    @Test
    @DisplayName("B04 / 1.12: Mutating session endpoint without CSRF token returns 403 FORBIDDEN")
    void mutatingRequestWithoutCsrfTokenReturns403() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/bookings")
                        .with(user("customer@tablemint.local").roles("CUSTOMER"))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "restaurantId": "10000000-0000-0000-0000-000000000001",
                                  "startsAt": "2026-11-27T13:00:00Z",
                                  "partySize": 2,
                                  "consentAccepted": true,
                                  "consentVersion": "1.0"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("B04 / 1.12: Cross-owner and cross-customer resource access returns 404 NOT_FOUND (not 403)")
    void crossTenantAccessReturns404InsteadOf403() throws Exception {
        UUID foreignRestaurantId = UUID.fromString("90000000-0000-0000-0000-000000000099");
        UUID foreignBookingId = UUID.fromString("80000000-0000-0000-0000-000000000088");

        when(restaurantAdminService.getManagedRestaurant(eq(foreignRestaurantId), eq("owner1@tablemint.local")))
                .thenThrow(new DomainException(ErrorCode.NOT_FOUND));
        when(bookingService.getBooking(eq(foreignBookingId), eq("customer1@tablemint.local")))
                .thenThrow(new DomainException(ErrorCode.NOT_FOUND));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/admin/restaurants/" + foreignRestaurantId)
                        .with(user("owner1@tablemint.local").roles("OWNER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/bookings/" + foreignBookingId)
                        .with(user("customer1@tablemint.local").roles("CUSTOMER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("B04 / US-P09: Owner with mustChangePassword=true gets 403 PASSWORD_CHANGE_REQUIRED on admin operations")
    void mustChangePasswordOwnerBlockedWith403PasswordChangeRequired() throws Exception {
        when(restaurantAdminService.listManagedRestaurants("temp-owner@tablemint.local"))
                .thenThrow(new DomainException(ErrorCode.PASSWORD_CHANGE_REQUIRED));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/admin/restaurants")
                        .with(user("temp-owner@tablemint.local").roles("OWNER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    }

    private MockHttpServletRequestBuilder buildRequest(EndpointProbe probe, boolean includeCsrf) {
        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.request(probe.method(), probe.uri());
        if (includeCsrf && probe.method() != HttpMethod.GET) {
            builder.with(csrf());
        }
        probe.headers().forEach(builder::header);
        if (probe.jsonBody() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(probe.jsonBody());
        }
        return builder;
    }

    private MockHttpServletRequestBuilder applyActor(MockHttpServletRequestBuilder builder, String actor) {
        return switch (actor) {
            case "ANONYMOUS" -> builder;
            case "BOT" -> builder.header("Authorization", "Bearer " + BOT_TOKEN);
            case "CUSTOMER" -> builder.with(user("customer@tablemint.local").roles("CUSTOMER"));
            case "OWNER" -> builder.with(user("owner@tablemint.local").roles("OWNER"));
            case "MODERATOR" -> builder.with(user("moderator@tablemint.local").roles("MODERATOR"));
            default -> throw new IllegalArgumentException("Unknown actor: " + actor);
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, OpenApiOperation> loadOpenApiOperations() throws Exception {
        Path contractPath = Files.exists(Path.of("../contract/openapi.yaml"))
                ? Path.of("../contract/openapi.yaml")
                : Path.of("backend/contract/openapi.yaml");
        assertTrue(Files.exists(contractPath), "Could not locate contract/openapi.yaml at " + contractPath.toAbsolutePath());

        Yaml yaml = new Yaml();
        Map<String, Object> root;
        try (InputStream is = Files.newInputStream(contractPath)) {
            root = yaml.load(is);
        }

        Map<String, Object> paths = (Map<String, Object>) root.get("paths");
        Map<String, OpenApiOperation> ops = new LinkedHashMap<>();
        Set<String> httpMethods = Set.of("get", "post", "put", "patch", "delete");

        for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
            String path = pathEntry.getKey();
            Map<String, Object> methods = (Map<String, Object>) pathEntry.getValue();
            for (Map.Entry<String, Object> methodEntry : methods.entrySet()) {
                String m = methodEntry.getKey().toLowerCase();
                if (!httpMethods.contains(m)) continue;
                Map<String, Object> opMap = (Map<String, Object>) methodEntry.getValue();
                String operationId = (String) opMap.get("operationId");
                List<String> xAccess = (List<String>) opMap.get("x-access");
                ops.put(operationId, new OpenApiOperation(
                        operationId,
                        HttpMethod.valueOf(m.toUpperCase()),
                        path,
                        xAccess
                ));
            }
        }
        return ops;
    }

    private Map<String, EndpointProbe> buildProbes() {
        String id = SAMPLE_ID.toString();
        Map<String, EndpointProbe> m = new LinkedHashMap<>();

        m.put("registerCustomer", EndpointProbe.of(HttpMethod.POST, "/api/v1/auth/register",
                """
                {"email":"new@tablemint.local","password":"Password123!","displayName":"New User","consentAccepted":true,"consentVersion":"1.0"}
                """));
        m.put("login", EndpointProbe.of(HttpMethod.POST, "/api/v1/auth/login",
                """
                {"email":"user@tablemint.local","password":"Password123!"}
                """));
        m.put("logout", EndpointProbe.of(HttpMethod.POST, "/api/v1/auth/logout", null));
        m.put("getCurrentUser", EndpointProbe.of(HttpMethod.GET, "/api/v1/auth/me", null));
        m.put("changePassword", EndpointProbe.of(HttpMethod.POST, "/api/v1/auth/password",
                """
                {"currentPassword":"OldPassword123!","newPassword":"NewPassword123!"}
                """));

        m.put("listRestaurants", EndpointProbe.of(HttpMethod.GET, "/api/v1/restaurants", null));
        m.put("getRestaurant", EndpointProbe.of(HttpMethod.GET, "/api/v1/restaurants/" + id, null));
        m.put("getMenu", EndpointProbe.of(HttpMethod.GET, "/api/v1/restaurants/" + id + "/menu", null));
        m.put("getAvailability", EndpointProbe.of(HttpMethod.GET, "/api/v1/restaurants/" + id + "/availability?date=2026-11-27&partySize=2", null));
        m.put("createContactRequest", EndpointProbe.of(HttpMethod.POST, "/api/v1/restaurants/" + id + "/contact-requests",
                """
                {"name":"Guest","phone":"+996555123456","message":"Hello","consentAccepted":true,"consentVersion":"1.0"}
                """));

        m.put("createBooking", EndpointProbe.withIdem(HttpMethod.POST, "/api/v1/bookings",
                """
                {"restaurantId":"10000000-0000-0000-0000-000000000001","startsAt":"2026-11-27T13:00:00Z","partySize":2,"consentAccepted":true,"consentVersion":"1.0"}
                """));
        m.put("listMyBookings", EndpointProbe.of(HttpMethod.GET, "/api/v1/me/bookings", null));
        m.put("getBooking", EndpointProbe.of(HttpMethod.GET, "/api/v1/bookings/" + id, null));
        m.put("cancelBooking", EndpointProbe.of(HttpMethod.POST, "/api/v1/bookings/" + id + "/cancel", null));
        m.put("rescheduleBooking", EndpointProbe.withIdem(HttpMethod.POST, "/api/v1/bookings/" + id + "/reschedule",
                """
                {"startsAt":"2026-11-27T14:00:00Z"}
                """));

        m.put("createGuestBooking", EndpointProbe.withIdem(HttpMethod.POST, "/api/v1/guest/bookings",
                """
                {"restaurantId":"10000000-0000-0000-0000-000000000001","startsAt":"2026-11-27T13:00:00Z","partySize":2,"guestName":"Aidana","guestPhone":"+996555123456","telegramUserId":777,"consentAccepted":true,"consentVersion":"1.0"}
                """));

        m.put("listManagedRestaurants", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/restaurants", null));
        m.put("createRestaurant", EndpointProbe.of(HttpMethod.POST, "/api/v1/admin/restaurants",
                """
                {"ownerId":"10000000-0000-0000-0000-000000000001","name":"Arzu","address":"Chui 100","phone":"+996555111222"}
                """));
        m.put("getManagedRestaurant", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/restaurants/" + id, null));
        m.put("updateRestaurant", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/restaurants/" + id,
                """
                {"name":"Arzu Updated"}
                """));
        m.put("setPublication", EndpointProbe.of(HttpMethod.PUT, "/api/v1/admin/restaurants/" + id + "/publication",
                """
                {"status":"PUBLISHED"}
                """));
        m.put("replaceOpeningHours", EndpointProbe.of(HttpMethod.PUT, "/api/v1/admin/restaurants/" + id + "/opening-hours",
                """
                [{"dayOfWeek":1,"opensAt":"10:00:00","closesAt":"22:00:00"}]
                """));

        m.put("listTables", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/restaurants/" + id + "/tables", null));
        m.put("createTable", EndpointProbe.of(HttpMethod.POST, "/api/v1/admin/restaurants/" + id + "/tables",
                """
                {"label":"A1","seats":2,"active":true}
                """));
        m.put("replaceTables", EndpointProbe.of(HttpMethod.PUT, "/api/v1/admin/restaurants/" + id + "/tables",
                """
                [{"label":"A1","seats":2,"active":true}]
                """));
        m.put("updateTable", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/tables/" + id,
                """
                {"seats":4}
                """));
        m.put("deleteTable", EndpointProbe.of(HttpMethod.DELETE, "/api/v1/admin/tables/" + id, null));

        m.put("getManagedMenu", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/restaurants/" + id + "/menu", null));
        m.put("replaceManagedMenu", EndpointProbe.of(HttpMethod.PUT, "/api/v1/admin/restaurants/" + id + "/menu",
                """
                {"sections":[]}
                """));
        m.put("createMenuSection", EndpointProbe.of(HttpMethod.POST, "/api/v1/admin/restaurants/" + id + "/menu-sections",
                """
                {"name":"Drinks","position":0}
                """));
        m.put("updateMenuSection", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/menu-sections/" + id,
                """
                {"name":"Hot Drinks"}
                """));
        m.put("deleteMenuSection", EndpointProbe.of(HttpMethod.DELETE, "/api/v1/admin/menu-sections/" + id, null));
        m.put("createMenuItem", EndpointProbe.of(HttpMethod.POST, "/api/v1/admin/menu-sections/" + id + "/items",
                """
                {"name":"Tea","priceAmount":"150.00","available":true}
                """));
        m.put("updateMenuItem", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/menu-items/" + id,
                """
                {"priceAmount":"180.00"}
                """));
        m.put("deleteMenuItem", EndpointProbe.of(HttpMethod.DELETE, "/api/v1/admin/menu-items/" + id, null));

        m.put("listRestaurantBookings", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/restaurants/" + id + "/bookings?fromDate=2026-11-26&toDate=2026-11-28", null));
        m.put("listContactRequests", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/contact-requests", null));
        m.put("updateContactRequest", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/contact-requests/" + id,
                """
                {"status":"HANDLED"}
                """));
        m.put("getBookingStats", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/stats/bookings?fromDate=2026-11-20&toDate=2026-11-27", null));

        m.put("listUsers", EndpointProbe.of(HttpMethod.GET, "/api/v1/admin/users", null));
        m.put("createOwner", EndpointProbe.of(HttpMethod.POST, "/api/v1/admin/owners",
                """
                {"email":"owner-new@tablemint.local","displayName":"New Owner"}
                """));
        m.put("updateUser", EndpointProbe.of(HttpMethod.PATCH, "/api/v1/admin/users/" + id,
                """
                {"status":"DISABLED"}
                """));
        m.put("chatWithAssistant", EndpointProbe.of(HttpMethod.POST, "/api/v1/assistant/chat",
                """
                {"message":"Recommend a restaurant in Bishkek","partySize":2,"locale":"ru"}
                """));

        return m;
    }
}
