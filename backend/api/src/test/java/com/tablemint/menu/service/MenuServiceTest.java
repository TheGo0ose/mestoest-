package com.tablemint.menu.service;

import com.tablemint.auth.service.AuthService;
import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.menu.model.MenuItem;
import com.tablemint.menu.model.MenuSection;
import com.tablemint.menu.repository.MenuItemRepository;
import com.tablemint.menu.repository.MenuSectionRepository;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.repository.RestaurantRepository;
import com.tablemint.user.model.AppUser;
import com.tablemint.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MenuServiceTest {

    @Mock private MenuSectionRepository sectionRepository;
    @Mock private MenuItemRepository itemRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private AuthService authService;

    private MenuService menuService;
    private UUID ownerId;
    private UUID restaurantId;
    private AppUser owner;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        menuService = new MenuService(sectionRepository, itemRepository, restaurantRepository, authService);
        ownerId = UUID.randomUUID();
        restaurantId = UUID.randomUUID();

        owner = new AppUser();
        owner.setId(ownerId);
        owner.setEmail("owner@tablemint.local");
        owner.setRole(UserRole.OWNER);

        restaurant = new Restaurant();
        restaurant.setId(restaurantId);
        restaurant.setOwnerId(ownerId);
    }

    @Test
    @DisplayName("MenuService covers section/item CRUD, batch replaceManagedMenu, price BigDecimal validation, and tenant check")
    void menuServiceAllBranches() {
        when(authService.requireActiveUser("owner@tablemint.local")).thenReturn(owner);
        when(restaurantRepository.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        UUID secId = UUID.randomUUID();
        MenuSection sec = new MenuSection();
        sec.setId(secId);
        sec.setRestaurantId(restaurantId);
        sec.setName("Drinks");
        sec.setPosition(0);

        when(sectionRepository.save(any(MenuSection.class))).thenAnswer(inv -> {
            MenuSection s = inv.getArgument(0);
            if (s.getId() == null) s.setId(secId);
            return s;
        });
        when(sectionRepository.findById(secId)).thenReturn(Optional.of(sec));

        var createdSec = menuService.createSection(restaurantId, " Drinks ", 0, "owner@tablemint.local");
        assertEquals("Drinks", createdSec.name());

        var updatedSec = menuService.updateSection(secId, "Hot Drinks", 2, "owner@tablemint.local");
        assertEquals("Hot Drinks", updatedSec.name());
        assertEquals(2, updatedSec.position());

        UUID itemId = UUID.randomUUID();
        when(itemRepository.save(any(MenuItem.class))).thenAnswer(inv -> {
            MenuItem i = inv.getArgument(0);
            if (i.getId() == null) i.setId(itemId);
            return i;
        });

        var createdItem = menuService.createItem(secId, " Tea ", "Green", "150.5", true, 0, "owner@tablemint.local");
        assertEquals("150.50", createdItem.priceAmount());
        assertEquals("150.50", createdItem.price());

        // Invalid / negative price
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                menuService.createItem(secId, "Bad", null, "-10.00", true, 0, "owner@tablemint.local")).getErrorCode());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(DomainException.class, () ->
                menuService.createItem(secId, "Bad", null, "abc", true, 0, "owner@tablemint.local")).getErrorCode());

        MenuItem existingItem = new MenuItem();
        existingItem.setId(itemId);
        existingItem.setSectionId(secId);
        existingItem.setName("Tea");
        existingItem.setPriceAmount(new BigDecimal("150.50"));
        existingItem.setCurrency("KGS");
        existingItem.setAvailable(true);
        when(itemRepository.findById(itemId)).thenReturn(Optional.of(existingItem));

        var updatedItem = menuService.updateItem(itemId, "Black Tea", "Earl Grey", "180", false, 1, "owner@tablemint.local");
        assertEquals("180.00", updatedItem.priceAmount());
        assertFalse(updatedItem.available());

        // Batch replaceManagedMenu
        when(sectionRepository.findByRestaurantIdOrderByPositionAsc(restaurantId)).thenReturn(List.of(sec));
        when(itemRepository.findBySectionIdOrderByPositionAsc(secId)).thenReturn(List.of(existingItem));
        var replaced = menuService.replaceManagedMenu(restaurantId, List.of(
                new MenuService.SyncMenuSectionCmd(null, "Main", 0, List.of(
                        new MenuService.SyncMenuItemCmd(null, "Lagman", "Hand-pulled", null, "420", true, 0)
                ))
        ), "owner@tablemint.local");
        assertEquals(1, replaced.sections().size());

        menuService.deleteItem(itemId, "owner@tablemint.local");
        verify(itemRepository).delete(existingItem);

        menuService.deleteSection(secId, "owner@tablemint.local");
        verify(sectionRepository).delete(sec);

        // Foreign owner gets 404 NOT_FOUND
        AppUser foreign = new AppUser();
        foreign.setId(UUID.randomUUID());
        foreign.setRole(UserRole.OWNER);
        when(authService.requireActiveUser("foreign@tablemint.local")).thenReturn(foreign);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(DomainException.class, () ->
                menuService.getManagedMenu(restaurantId, "foreign@tablemint.local")).getErrorCode());
    }
}
