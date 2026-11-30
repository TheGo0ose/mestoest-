package com.tablemint.restaurant.service;

import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import com.tablemint.menu.model.MenuItem;
import com.tablemint.menu.model.MenuSection;
import com.tablemint.menu.repository.MenuItemRepository;
import com.tablemint.menu.repository.MenuSectionRepository;
import com.tablemint.restaurant.model.OpeningHours;
import com.tablemint.restaurant.model.Restaurant;
import com.tablemint.restaurant.model.RestaurantStatus;
import com.tablemint.restaurant.repository.OpeningHoursRepository;
import com.tablemint.restaurant.repository.RestaurantRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class RestaurantCatalogService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter HH_MM_SS = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final RestaurantRepository restaurantRepository;
    private final OpeningHoursRepository openingHoursRepository;
    private final MenuSectionRepository menuSectionRepository;
    private final MenuItemRepository menuItemRepository;

    public RestaurantCatalogService(
            RestaurantRepository restaurantRepository,
            OpeningHoursRepository openingHoursRepository,
            MenuSectionRepository menuSectionRepository,
            MenuItemRepository menuItemRepository
    ) {
        this.restaurantRepository = restaurantRepository;
        this.openingHoursRepository = openingHoursRepository;
        this.menuSectionRepository = menuSectionRepository;
        this.menuItemRepository = menuItemRepository;
    }

    public record OpeningHoursDto(
            Integer dayOfWeek,
            String opensAt,
            String closesAt,
            Integer day,
            String opens,
            String closes
    ) {
        public OpeningHoursDto(int dayOfWeek, String opensAt, String closesAt) {
            this(
                    dayOfWeek,
                    opensAt,
                    closesAt,
                    dayOfWeek,
                    opensAt != null && opensAt.length() >= 5 ? opensAt.substring(0, 5) : opensAt,
                    closesAt != null && closesAt.length() >= 5 ? closesAt.substring(0, 5) : closesAt
            );
        }

        public static OpeningHoursDto fromEntity(OpeningHours oh) {
            return new OpeningHoursDto(
                    oh.getDayOfWeek(),
                    oh.getOpensAt().format(HH_MM_SS),
                    oh.getClosesAt().format(HH_MM_SS),
                    oh.getDayOfWeek(),
                    oh.getOpensAt().format(HH_MM),
                    oh.getClosesAt().format(HH_MM)
            );
        }

        public int effectiveDay() {
            if (dayOfWeek != null) return dayOfWeek;
            if (day != null) return day;
            return 0;
        }

        public String effectiveOpens() {
            return opensAt != null ? opensAt : opens;
        }

        public String effectiveCloses() {
            return closesAt != null ? closesAt : closes;
        }
    }

    public record RestaurantDetailDto(
            UUID id,
            String name,
            String city,
            String description,
            String about,
            String address,
            String phone,
            String image,
            String timeZone,
            int sittingMinutes,
            int slotMinutes,
            List<OpeningHoursDto> openingHours,
            List<OpeningHoursDto> hours
    ) {
        public static RestaurantDetailDto fromEntity(Restaurant r, List<OpeningHours> hoursList) {
            List<OpeningHoursDto> mappedHours = hoursList.stream().map(OpeningHoursDto::fromEntity).toList();
            String desc = r.getDescription() != null ? r.getDescription() : "";
            String aboutText = (r.getAbout() != null && !r.getAbout().isBlank()) ? r.getAbout() : desc;
            return new RestaurantDetailDto(
                    r.getId(),
                    r.getName(),
                    r.getCity() != null ? r.getCity() : "Бишкек",
                    desc,
                    aboutText,
                    r.getAddress(),
                    r.getPhone(),
                    r.getImage(),
                    r.getTimeZone(),
                    r.getSittingMinutes(),
                    r.getSlotMinutes(),
                    mappedHours,
                    mappedHours
            );
        }
    }

    public record RestaurantPageDto(
            List<RestaurantDetailDto> items,
            int page,
            int size,
            long totalItems
    ) {}

    public record PublicMenuItemDto(
            UUID id,
            String name,
            String description,
            String priceAmount,
            String price,
            String currency,
            boolean available
    ) {}

    public record PublicMenuSectionDto(
            UUID id,
            String name,
            List<PublicMenuItemDto> items
    ) {}

    public record PublicMenuDto(
            List<PublicMenuSectionDto> sections
    ) {}

    @Transactional(readOnly = true)
    public RestaurantPageDto listRestaurants(String query, int page, int size) {
        int boundedSize = Math.min(Math.max(size, 1), 100);
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), boundedSize);

        String trimmed = (query != null && !query.isBlank()) ? query.trim() : null;
        Page<Restaurant> result = restaurantRepository.searchByStatus(RestaurantStatus.PUBLISHED, trimmed, pageRequest);

        List<RestaurantDetailDto> items = result.getContent().stream()
                .map(r -> {
                    List<OpeningHours> hours = openingHoursRepository.findByRestaurantIdOrderByDayOfWeekAsc(r.getId());
                    return RestaurantDetailDto.fromEntity(r, hours);
                })
                .toList();

        return new RestaurantPageDto(items, result.getNumber(), result.getSize(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public RestaurantDetailDto getRestaurant(UUID restaurantId) {
        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND));

        if (restaurant.getStatus() != RestaurantStatus.PUBLISHED) {
            throw new DomainException(ErrorCode.NOT_FOUND);
        }

        List<OpeningHours> hours = openingHoursRepository.findByRestaurantIdOrderByDayOfWeekAsc(restaurantId);
        return RestaurantDetailDto.fromEntity(restaurant, hours);
    }

    @Transactional(readOnly = true)
    public PublicMenuDto getMenu(UUID restaurantId) {
        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new DomainException(ErrorCode.NOT_FOUND));

        if (restaurant.getStatus() != RestaurantStatus.PUBLISHED) {
            throw new DomainException(ErrorCode.NOT_FOUND);
        }

        List<MenuSection> sections = menuSectionRepository.findByRestaurantIdOrderByPositionAsc(restaurantId);
        List<PublicMenuSectionDto> sectionDtos = new ArrayList<>();

        for (MenuSection sec : sections) {
            List<MenuItem> items = menuItemRepository.findBySectionIdAndAvailableTrueOrderByPositionAsc(sec.getId());
            List<PublicMenuItemDto> itemDtos = items.stream()
                    .map(i -> {
                        String formattedPrice = i.getPriceAmount().setScale(2, RoundingMode.HALF_UP).toPlainString();
                        return new PublicMenuItemDto(
                                i.getId(),
                                i.getName(),
                                i.getDescription() != null ? i.getDescription() : "",
                                formattedPrice,
                                formattedPrice,
                                i.getCurrency(),
                                i.isAvailable()
                        );
                    })
                    .toList();
            sectionDtos.add(new PublicMenuSectionDto(sec.getId(), sec.getName(), itemDtos));
        }

        return new PublicMenuDto(sectionDtos);
    }
}
