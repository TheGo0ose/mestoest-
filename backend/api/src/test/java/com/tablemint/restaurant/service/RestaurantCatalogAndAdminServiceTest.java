package com.tablemint.restaurant.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.booking.repository.BookingRepository;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.menu.model.MenuItem;
import com.tablemint.menu.model.MenuSection;
import com.tablemint.menu.repository.MenuItemRepository;
import com.tablemint.menu.repository.MenuSectionRepository;
import com.tablemint.restaurant.model.DiningTable;
import com.tablemint.restaurant.model.OpeningHours;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.model.RestaurantStatus;
import com.tablemint.restaurant.repository.DiningTableRepository;
import com.tablemint.restaurant.repository.OpeningHoursRepository;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.restaurant.service.RestaurantCatalogService.OpeningHoursDto;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import com.tablemint.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RestaurantCatalogAndAdminServiceTest {

    @Mock private RestaurantRepository restaurantRepository;
    @Mock private OpeningHoursRepository openingHoursRepository;
    @Mock private DiningTableRepository tableRepository;
    @Mock private MenuSectionRepository menuSectionRepository;
    @Mock private MenuItemRepository menuItemRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuthService authService;

    private Clock clock;
    private RestaurantCatalogService catalogService;
    private RestaurantAdminService adminService;

    private UUID ownerId;
    private UUID restaurantId;
    private AppUser owner;
    private AppUser moderator;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(Instant.parse("2026-11-05T10:00:00Z"), ZoneId.of("Asia/Bishkek"));
        catalogService = new RestaurantCatalogService(restaurantRepository, openingHoursRepository, menuSectionRepository, menuItemRepository);
        adminService = new RestaurantAdminService(
                restaurantRepository, openingHoursRepository, tableRepository,
                menuSectionRepository, menuItemRepository, bookingRepository,
                userRepository, authService, clock
        );

        ownerId = UUID.randomUUID();
        restaurantId = UUID.randomUUID();

        owner = new AppUser();
        owner.setId(ownerId);
        owner.setEmail("owner@tablemint.local");
        owner.setDisplayName("Owner");
        owner.setRole(UserRole.OWNER);

        moderator = new AppUser();
        moderator.setId(UUID.randomUUID());
        moderator.setEmail("mod@tablemint.local");
        moderator.setDisplayName("Mod");
        moderator.setRole(UserRole.MODERATOR);

        restaurant = new Restaurant();
        restaurant.setId(restaurantId);
        restaurant.setOwnerId(ownerId);
        restaurant.setName("Arzu");
        restaurant.setCity("Бишкек");
        restaurant.setDescription("Desc");
        restaurant.setAddress("Addr");
        restaurant.setPhone("+996555111222");
        restaurant.setTimeZone("Asia/Bishkek");
        restaurant.setStatus(RestaurantStatus.PUBLISHED);
        restaurant.setSittingMinutes(120);
        restaurant.setSlotMinutes(30);
        restaurant.setMinLeadMinutes(60);
        restaurant.setMaxAdvanceDays(60);
        restaurant.setCreatedAt(Instant.now(clock));
    }

    @Test
    @DisplayName("RestaurantCatalogService lists published restaurants, returns card & public menu, and hides unpublished")
    void catalogServiceAllBranches() {
        OpeningHours oh = new OpeningHours();
        oh.setId(UUID.randomUUID());
        oh.setRestaurantId(restaurantId);
        oh.setDayOfWeek(1);
        oh.setOpensAt(LocalTime.of(10, 0));
        oh.setClosesAt(LocalTime.of(22, 0));

        when(restaurantRepository.searchByStatus(eq(RestaurantStatus.PUBLISHED), eq("Arzu"), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(restaurant), PageRequest.of(0, 20), 1));
        when(openingHoursRepository.findByRestaurantIdOrderByDayOfWeekAsc(restaurantId)).thenReturn(List.of(oh));

        var page = catalogService.listRestaurants(" Arzu ", 0, 20);
        assertEquals(1, page.totalItems());
        assertEquals("10:00", page.items().get(0).hours().get(0).opens());

        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        assertEquals("Arzu", catalogService.getRestaurant(restaurantId).name());

        MenuSection sec = new MenuSection();
        sec.setId(UUID.randomUUID());
        sec.setRestaurantId(restaurantId);
        sec.setName("Main");
        MenuItem item = new MenuItem();
        item.setId(UUID.randomUUID());
        item.setSectionId(sec.getId());
        item.setName("Plov");
        item.setPriceAmount(new BigDecimal("550.00"));
        item.setCurrency("KGS");
        item.setAvailable(true);

        when(menuSectionRepository.findByRestaurantIdOrderByPositionAsc(restaurantId)).thenReturn(List.of(sec));
        when(menuItemRepository.findBySectionIdAndAvailableTrueOrderByPositionAsc(sec.getId())).thenReturn(List.of(item));
        var menu = catalogService.getMenu(restaurantId);
        assertEquals("550.00", menu.sections().get(0).items().get(0).price());

        // Unpublished restaurant -> 404 NOT_FOUND
        restaurant.setStatus(RestaurantStatus.HIDDEN);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () -> catalogService.getRestaurant(restaurantId)).getErrorCode());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () -> catalogService.getMenu(restaurantId)).getErrorCode());
    }

    @Test
    @DisplayName("RestaurantAdminService covers create, update, publication checklist, opening hours, and table sync/CRUD with TABLE_IN_USE")
    void adminServiceAllBranches() {
        when(authService.requireActiveUser("mod@tablemint.local")).thenReturn(moderator);
        when(authService.requireActiveUser("owner@tablemint.local")).thenReturn(owner);
        when(userRepository.findById(ownerId)).thenReturn(Optional.of(owner));
        when(userRepository.findAllById(any())).thenReturn(List.of(owner));
        when(restaurantRepository.save(any(Restaurant.class))).thenAnswer(inv -> {
            Restaurant r = inv.getArgument(0);
            if (r.getId() == null) r.setId(restaurantId);
            return r;
        });

        // createRestaurant: non-moderator forbidden, non-OWNER target fails validation, moderator succeeds
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(DomainException.class, () ->
                adminService.createRestaurant(new RestaurantAdminService.CreateRestaurantCmd(
                        ownerId, "New", "Бишкек", "D", null, "Addr", "+996555", null), "owner@tablemint.local")
        ).getErrorCode());

        var created = adminService.createRestaurant(new RestaurantAdminService.CreateRestaurantCmd(
                ownerId, "New", "Бишкек", "D", null, "Addr", "+996555", "/img.jpg"), "mod@tablemint.local");
        assertEquals(RestaurantStatus.DRAFT, created.status());

        // listManagedRestaurants for owner & moderator
        when(restaurantRepository.findAll()).thenReturn(List.of(restaurant));
        when(restaurantRepository.findByOwnerId(ownerId)).thenReturn(List.of(restaurant));
        assertEquals(1, adminService.listManagedRestaurants("mod@tablemint.local").size());
        assertEquals(1, adminService.listManagedRestaurants("owner@tablemint.local").size());

        // updateRestaurant: valid + invalid slotMinutes
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(restaurant));
        var updated = adminService.updateRestaurant(restaurantId, new RestaurantAdminService.UpdateRestaurantCmd(
                "Arzu 2", "Ош", "New desc", "New about", "New addr", "+996777", "", 90, 30, 30, 45
        ), "owner@tablemint.local");
        assertEquals("Arzu 2", updated.name());
        assertNull(updated.image());

        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                adminService.updateRestaurant(restaurantId, new RestaurantAdminService.UpdateRestaurantCmd(
                        null, null, null, null, null, null, null, 90, 25, null, null
                ), "owner@tablemint.local")).getErrorCode());

        // setPublication: RESTAURANT_NOT_READY vs PUBLISHED ready vs HIDDEN
        when(openingHoursRepository.findByRestaurantIdOrderByDayOfWeekAsc(restaurantId)).thenReturn(List.of());
        assertEquals(ErrorCode.RESTAURANT_NOT_READY, assertThrows(DomainException.class, () ->
                adminService.setPublication(restaurantId, RestaurantStatus.PUBLISHED, "owner@tablemint.local")
        ).getErrorCode());

        OpeningHours oh = new OpeningHours();
        oh.setDayOfWeek(1);
        oh.setOpensAt(LocalTime.of(10, 0));
        oh.setClosesAt(LocalTime.of(22, 0));
        MenuSection sec = new MenuSection();
        sec.setId(UUID.randomUUID());
        MenuItem item = new MenuItem();
        item.setId(UUID.randomUUID());

        when(openingHoursRepository.findByRestaurantIdOrderByDayOfWeekAsc(restaurantId)).thenReturn(List.of(oh));
        when(tableRepository.findMaxActiveSeats(restaurantId)).thenReturn(4);
        when(menuSectionRepository.findByRestaurantIdOrderByPositionAsc(restaurantId)).thenReturn(List.of(sec));
        when(menuItemRepository.findBySectionIdOrderByPositionAsc(sec.getId())).thenReturn(List.of(item));

        assertEquals(RestaurantStatus.PUBLISHED,
                adminService.setPublication(restaurantId, RestaurantStatus.PUBLISHED, "owner@tablemint.local").status());
        assertEquals(RestaurantStatus.HIDDEN,
                adminService.setPublication(restaurantId, RestaurantStatus.HIDDEN, "owner@tablemint.local").status());

        // replaceOpeningHours: happy + duplicate day validation
        var savedHours = adminService.replaceOpeningHours(restaurantId,
                List.of(new OpeningHoursDto(null, null, null, 1, "10:00", "22:00")), "owner@tablemint.local");
        assertEquals(1, savedHours.size());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                adminService.replaceOpeningHours(restaurantId, List.of(
                        new OpeningHoursDto(1, "10:00:00", "22:00:00"),
                        new OpeningHoursDto(1, "11:00:00", "22:00:00")
                ), "owner@tablemint.local")).getErrorCode());

        // Tables: create, replaceTables, updateTable & deleteTable with TABLE_IN_USE protection
        UUID tId = UUID.randomUUID();
        DiningTable existing = new DiningTable();
        existing.setId(tId);
        existing.setRestaurantId(restaurantId);
        existing.setLabel("A1");
        existing.setSeats(4);
        existing.setActive(true);

        when(tableRepository.save(any(DiningTable.class))).thenAnswer(inv -> {
            DiningTable t = inv.getArgument(0);
            if (t.getId() == null) t.setId(UUID.randomUUID());
            return t;
        });
        when(tableRepository.findByRestaurantIdAndLabel(restaurantId, "B1")).thenReturn(Optional.empty());
        assertEquals("B1", adminService.createTable(restaurantId, "B1", 4, true, "owner@tablemint.local").label());

        when(tableRepository.findById(tId)).thenReturn(Optional.of(existing));
        when(bookingRepository.existsFutureConfirmedBookingsForTable(eq(tId), any())).thenReturn(true);
        assertEquals(ErrorCode.TABLE_IN_USE, assertThrows(DomainException.class, () ->
                adminService.updateTable(tId, "A1", 2, true, "owner@tablemint.local")).getErrorCode());
        assertEquals(ErrorCode.TABLE_IN_USE, assertThrows(DomainException.class, () ->
                adminService.deleteTable(tId, "owner@tablemint.local")).getErrorCode());

        when(bookingRepository.existsFutureConfirmedBookingsForTable(eq(tId), any())).thenReturn(false);
        when(bookingRepository.existsByTableId(tId)).thenReturn(false);
        assertEquals(6, adminService.updateTable(tId, "A1-upd", 6, true, "owner@tablemint.local").seats());

        when(tableRepository.findByRestaurantIdOrderByLabelAsc(restaurantId)).thenReturn(List.of(existing));
        adminService.replaceTables(restaurantId, List.of(
                new RestaurantAdminService.SyncTableItemCmd(tId.toString(), "A1", 6, true),
                new RestaurantAdminService.SyncTableItemCmd("new-1", "C1", 2, true)
        ), "owner@tablemint.local");

        adminService.deleteTable(tId, "owner@tablemint.local");
        verify(tableRepository).delete(existing);
    }
}
