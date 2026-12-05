package com.tablemint.bot.telegram;

import com.tablemint.bot.client.ApiDtos.*;
import com.tablemint.bot.client.ApiProblemException;
import com.tablemint.bot.client.TableMintApiClient;
import com.tablemint.bot.config.BotProperties;
import com.tablemint.bot.session.ChatSession;
import com.tablemint.bot.session.ChatSession.Step;
import com.tablemint.bot.session.ChatSessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardRemove;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
public class TableMintTelegramBot extends TelegramLongPollingBot {

    private static final Logger log = LoggerFactory.getLogger(TableMintTelegramBot.class);
    private static final DateTimeFormatter DISPLAY_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final BotProperties properties;
    private final TableMintApiClient apiClient;
    private final ChatSessionStore sessionStore;
    private final MessageSource messages;
    private final Clock clock;

    public TableMintTelegramBot(
            BotProperties properties,
            TableMintApiClient apiClient,
            ChatSessionStore sessionStore,
            MessageSource messageSource,
            Clock clock
    ) {
        super(properties.getTelegram().getToken());
        this.properties = properties;
        this.apiClient = apiClient;
        this.sessionStore = sessionStore;
        this.messages = messageSource;
        this.clock = clock;
    }

    @Override
    public String getBotUsername() {
        return properties.getTelegram().getUsername();
    }

    @Override
    public void onUpdateReceived(Update update) {
        try {
            if (update.hasCallbackQuery()) {
                handleCallback(update.getCallbackQuery());
            } else if (update.hasMessage()) {
                handleMessage(update.getMessage());
            }
        } catch (ApiProblemException ex) {
            Long chatId = extractChatId(update);
            if (chatId != null) {
                ChatSession session = sessionStore.getOrCreate(chatId);
                handleApiProblem(chatId, session, ex);
            }
        } catch (Exception ex) {
            log.error("Unexpected error while handling Telegram update: {}", ex.getClass().getSimpleName());
            Long chatId = extractChatId(update);
            if (chatId != null) {
                ChatSession session = sessionStore.getOrCreate(chatId);
                sendText(chatId, msg(session, "bot.error.unavailable"), null);
            }
        }
    }

    private void handleApiProblem(long chatId, ChatSession session, ApiProblemException ex) {
        if ("BOOKING_NO_AVAILABILITY".equals(ex.getCode()) && session.getBookingDate() != null
                && session.getRestaurantId() != null && session.getPartySize() > 0) {
            sendText(chatId, msg(session, "bot.error.api", ex.getLocalizedTitle()), null);
            loadAndShowSlots(chatId, session, session.getBookingDate());
            return;
        }
        if ("VALIDATION_FAILED".equals(ex.getCode()) && ex.getFieldErrors().containsKey("guestPhone")) {
            session.setStep(Step.BOOK_PHONE);
            sendText(chatId, msg(session, "bot.error.api", ex.getFieldErrors().get("guestPhone")), null);
            sendPhonePrompt(chatId, session);
            return;
        }
        sendText(chatId, msg(session, "bot.error.api", ex.getLocalizedTitle()), null);
    }

    private void handleMessage(Message message) {
        long chatId = message.getChatId();
        ChatSession session = sessionStore.getOrCreate(chatId);

        if (message.hasContact() && session.getStep() == Step.BOOK_PHONE) {
            String phone = normalizePhoneInput(message.getContact().getPhoneNumber());
            proceedToBookConsent(chatId, session, phone);
            return;
        }

        if (!message.hasText()) {
            return;
        }

        String text = message.getText().trim();
        if (text.equalsIgnoreCase("/start")) {
            session.resetFlow();
            if (!session.isLanguageSelected()) {
                showLanguagePicker(chatId, session);
            } else {
                sendWelcome(chatId, session);
            }
            return;
        }
        if (text.equalsIgnoreCase("/help")) {
            sendHelp(chatId, session);
            return;
        }
        if (text.equalsIgnoreCase("/restaurants")) {
            session.resetFlow();
            showRestaurants(chatId, session, "REST:");
            return;
        }
        if (text.equalsIgnoreCase("/lang")) {
            showLanguagePicker(chatId, session);
            return;
        }
        if (text.equalsIgnoreCase("/ai")) {
            session.resetFlow();
            session.setStep(Step.AI_CHAT);
            sendText(chatId, msg(session, "bot.ai.prompt"), cancelInlineMarkup(session));
            return;
        }
        if (text.equalsIgnoreCase("/cancel") || text.equals(msg(session, "bot.btn.cancel"))) {
            session.resetFlow();
            sendRemoveReplyKeyboard(chatId, msg(session, "bot.cancelled"));
            sendWelcome(chatId, session);
            return;
        }

        switch (session.getStep()) {
            case BOOK_PARTY_SIZE -> {
                try {
                    int party = Integer.parseInt(text);
                    if (party < 1) {
                        sendText(chatId, msg(session, "bot.book.invalidParty"), null);
                        return;
                    }
                    session.setPartySize(party);
                    askBookingDate(chatId, session);
                } catch (NumberFormatException e) {
                    sendText(chatId, msg(session, "bot.book.invalidParty"), null);
                }
            }
            case BOOK_DATE -> {
                try {
                    LocalDate date = LocalDate.parse(text);
                    loadAndShowSlots(chatId, session, date);
                } catch (DateTimeParseException e) {
                    sendText(chatId, msg(session, "bot.book.invalidDate"), null);
                }
            }
            case BOOK_NAME -> {
                if (text.isBlank()) {
                    sendText(chatId, msg(session, "bot.book.askName"), null);
                    return;
                }
                session.setGuestName(text);
                session.setStep(Step.BOOK_PHONE);
                sendPhonePrompt(chatId, session);
            }
            case BOOK_PHONE -> {
                if (text.isBlank()) {
                    sendPhonePrompt(chatId, session);
                    return;
                }
                proceedToBookConsent(chatId, session, normalizePhoneInput(text));
            }
            case CONTACT_NAME -> {
                session.setContactName(text);
                session.setStep(Step.CONTACT_INFO);
                sendText(chatId, msg(session, "bot.contact.askContactInfo"), cancelInlineMarkup(session));
            }
            case CONTACT_INFO -> {
                if (text.contains("@")) {
                    session.setContactEmail(text);
                    session.setContactPhone(null);
                } else {
                    session.setContactPhone(normalizePhoneInput(text));
                    session.setContactEmail(null);
                }
                session.setStep(Step.CONTACT_MESSAGE);
                sendText(chatId, msg(session, "bot.contact.askMessage"), cancelInlineMarkup(session));
            }
            case CONTACT_MESSAGE -> {
                session.setContactMessage(text);
                session.setStep(Step.CONTACT_CONSENT);
                InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                        .keyboardRow(List.of(button(msg(session, "bot.btn.consent"), "CONTACT_CONFIRM")))
                        .keyboardRow(List.of(button(msg(session, "bot.btn.declineConsent"), "CONSENT_DECLINE")))
                        .build();
                sendText(chatId, msg(session, "bot.contact.askConsent", session.getRestaurantName()), markup);
            }
            case AI_CHAT -> {
                long telegramUserId = message.getFrom() != null ? message.getFrom().getId() : chatId;
                handleAiChatMessage(chatId, telegramUserId, session, text);
            }
            default -> {
                if (!session.isLanguageSelected()) {
                    showLanguagePicker(chatId, session);
                } else {
                    sendWelcome(chatId, session);
                }
            }
        }
    }

    private void handleCallback(CallbackQuery cb) {
        long chatId = cb.getMessage().getChatId();
        long telegramUserId = cb.getFrom().getId();
        String data = cb.getData() != null ? cb.getData() : "";
        ChatSession session = sessionStore.getOrCreate(chatId);

        ackCallback(cb.getId());

        if (data.equals("RESTAURANTS")) {
            session.resetFlow();
            showRestaurants(chatId, session, "REST:");
        } else if (data.equals("MAIN_MENUS")) {
            session.resetFlow();
            showRestaurants(chatId, session, "MENU:");
        } else if (data.equals("MAIN_BOOK")) {
            session.resetFlow();
            showRestaurants(chatId, session, "BOOK:");
        } else if (data.equals("MAIN_CONTACT")) {
            session.resetFlow();
            showRestaurants(chatId, session, "CONTACT:");
        } else if (data.equals("AI_CHAT")) {
            session.resetFlow();
            session.setStep(Step.AI_CHAT);
            sendText(chatId, msg(session, "bot.ai.prompt"), cancelInlineMarkup(session));
        } else if (data.equals("LANG_MENU")) {
            showLanguagePicker(chatId, session);
        } else if (data.startsWith("LANG:")) {
            String lang = data.substring(5);
            session.setLocale("en".equalsIgnoreCase(lang) ? "en" : "ru");
            session.setLanguageSelected(true);
            sendText(chatId, msg(session, "bot.lang.updated"), null);
            sendWelcome(chatId, session);
        } else if (data.startsWith("REST:")) {
            UUID restId = UUID.fromString(data.substring(5));
            showRestaurantCard(chatId, session, restId);
        } else if (data.startsWith("MENU:")) {
            UUID restId = UUID.fromString(data.substring(5));
            showMenu(chatId, session, restId, 0);
        } else if (data.startsWith("MENU_PAGE:")) {
            String[] parts = data.substring(10).split(":");
            if (parts.length == 2) {
                UUID restId = UUID.fromString(parts[0]);
                int page = Integer.parseInt(parts[1]);
                showMenu(chatId, session, restId, page);
            }
        } else if (data.startsWith("BOOK:")) {
            UUID restId = UUID.fromString(data.substring(5));
            RestaurantDetailDto r = apiClient.getRestaurant(restId, session.getLocale());
            session.resetFlow();
            session.setRestaurantId(r.id());
            session.setRestaurantName(r.name());
            session.setStep(Step.BOOK_PARTY_SIZE);
            askPartySize(chatId, session);
        } else if (data.startsWith("PARTY:")) {
            int party = Integer.parseInt(data.substring(6));
            session.setPartySize(party);
            askBookingDate(chatId, session);
        } else if (data.startsWith("DATE:")) {
            LocalDate date = LocalDate.parse(data.substring(5));
            loadAndShowSlots(chatId, session, date);
        } else if (data.startsWith("SLOT:")) {
            int idx = Integer.parseInt(data.substring(5));
            List<String> slots = session.getAvailableSlots();
            if (idx >= 0 && idx < slots.size()) {
                session.setSelectedSlot(slots.get(idx));
                session.setIdempotencyKey(UUID.randomUUID().toString());
                session.setStep(Step.BOOK_NAME);
                sendText(chatId, msg(session, "bot.book.askName"), cancelInlineMarkup(session));
            }
        } else if (data.equals("BOOK_CONFIRM")) {
            submitGuestBooking(chatId, telegramUserId, session);
        } else if (data.startsWith("CONTACT:")) {
            UUID restId = UUID.fromString(data.substring(8));
            RestaurantDetailDto r = apiClient.getRestaurant(restId, session.getLocale());
            session.resetFlow();
            session.setRestaurantId(r.id());
            session.setRestaurantName(r.name());
            session.setStep(Step.CONTACT_NAME);
            sendText(chatId, msg(session, "bot.contact.askName", r.name()), cancelInlineMarkup(session));
        } else if (data.equals("CONTACT_CONFIRM")) {
            submitContactRequest(chatId, telegramUserId, session);
        } else if (data.equals("CONSENT_DECLINE")) {
            session.resetFlow();
            sendRemoveReplyKeyboard(chatId, msg(session, "bot.consent.declined"));
            sendWelcome(chatId, session);
        } else if (data.equals("CANCEL")) {
            session.resetFlow();
            sendRemoveReplyKeyboard(chatId, msg(session, "bot.cancelled"));
            sendWelcome(chatId, session);
        }
    }

    private void sendWelcome(long chatId, ChatSession session) {
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(button(msg(session, "bot.btn.ai"), "AI_CHAT")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.menu"), "MAIN_MENUS")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.book"), "MAIN_BOOK")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.contact"), "MAIN_CONTACT")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.restaurants"), "RESTAURANTS")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.lang"), "LANG_MENU")))
                .build();
        sendText(chatId, msg(session, "bot.welcome"), markup);
    }

    private void handleAiChatMessage(long chatId, long telegramUserId, ChatSession session, String userQuery) {
        AssistantChatResponse response = apiClient.chatWithAssistant(
                new AssistantChatRequest(userQuery, null, null, session.getLocale(), telegramUserId),
                session.getLocale()
        );
        if (response == null) {
            sendText(chatId, msg(session, "bot.error.unavailable"), cancelInlineMarkup(session));
            return;
        }

        StringBuilder sb = new StringBuilder("🤖 ").append(response.reply());
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        if (response.recommendations() != null && !response.recommendations().isEmpty()) {
            sb.append("\n");
            for (AssistantRecommendationDto rec : response.recommendations()) {
                sb.append("\n🍽 ").append(rec.name());
                if (rec.city() != null && !rec.city().isBlank()) {
                    sb.append(" (").append(rec.city()).append(")");
                }
                if (rec.tablesSummary() != null && !rec.tablesSummary().isBlank()) {
                    sb.append("\n🪑 ").append(rec.tablesSummary());
                }
                if (rec.availableSlots() != null && !rec.availableSlots().isEmpty()) {
                    sb.append("\n🕒 ").append(msg(session, "bot.ai.slots", String.join(", ", rec.availableSlots())));
                }
                if (rec.bookingUrl() != null && !rec.bookingUrl().isBlank()) {
                    sb.append("\n🔗 ").append(msg(session, "bot.ai.link", rec.bookingUrl()));
                }
                sb.append("\n");

                List<InlineKeyboardButton> btnRow = new ArrayList<>();
                btnRow.add(button(msg(session, "bot.btn.bookShort", rec.name()), "BOOK:" + rec.restaurantId()));
                if (isPublicHttpsUrl(rec.bookingUrl())) {
                    btnRow.add(InlineKeyboardButton.builder()
                            .text(msg(session, "bot.btn.openLink"))
                            .url(rec.bookingUrl())
                            .build());
                }
                rows.add(btnRow);
            }
        }
        rows.add(List.of(button(msg(session, "bot.btn.cancel"), "CANCEL")));
        sendText(chatId, sb.toString(), new InlineKeyboardMarkup(rows));
    }

    private boolean isPublicHttpsUrl(String url) {
        return url != null
                && url.startsWith("https://")
                && !url.contains("localhost")
                && !url.contains("127.0.0.1");
    }

    private void sendHelp(long chatId, ChatSession session) {
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(button(msg(session, "bot.btn.restaurants"), "RESTAURANTS")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.lang"), "LANG_MENU")))
                .build();
        sendText(chatId, msg(session, "bot.help"), markup);
    }

    private void showLanguagePicker(long chatId, ChatSession session) {
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(
                        button("🇷🇺 Русский", "LANG:ru"),
                        button("🇬🇧 English", "LANG:en")
                ))
                .build();
        sendText(chatId, msg(session, "bot.lang.select"), markup);
    }

    private void showRestaurants(long chatId, ChatSession session, String targetPrefix) {
        List<RestaurantDetailDto> list = apiClient.listRestaurants(session.getLocale());
        if (list.isEmpty()) {
            sendText(chatId, msg(session, "bot.restaurants.empty"), null);
            return;
        }
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (RestaurantDetailDto r : list) {
            String citySuffix = r.city() != null && !r.city().isBlank() ? " · " + r.city() : "";
            rows.add(List.of(button("🍽 " + r.name() + citySuffix, targetPrefix + r.id())));
        }
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup(rows);
        sendText(chatId, msg(session, "bot.restaurants.title", list.size()), markup);
    }

    private void showRestaurantCard(long chatId, ChatSession session, UUID restaurantId) {
        RestaurantDetailDto r = apiClient.getRestaurant(restaurantId, session.getLocale());
        String hoursSummary = formatOpeningHours(r.openingHours(), session);
        String text = msg(
                session,
                "bot.restaurant.card",
                r.name(),
                r.city() != null ? r.city() : "Бишкек",
                r.description() != null ? r.description() : "",
                r.address(),
                r.phone(),
                hoursSummary
        );

        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(button(msg(session, "bot.btn.menu"), "MENU:" + r.id())))
                .keyboardRow(List.of(button(msg(session, "bot.btn.book"), "BOOK:" + r.id())))
                .keyboardRow(List.of(button(msg(session, "bot.btn.contact"), "CONTACT:" + r.id())))
                .keyboardRow(List.of(button(msg(session, "bot.btn.back"), "RESTAURANTS")))
                .build();
        sendText(chatId, text, markup);
    }

    private void showMenu(long chatId, ChatSession session, UUID restaurantId, int requestedPage) {
        RestaurantDetailDto r = apiClient.getRestaurant(restaurantId, session.getLocale());
        PublicMenuDto menu = apiClient.getMenu(restaurantId, session.getLocale());

        List<PublicMenuSectionDto> nonEmptySections = new ArrayList<>();
        if (menu != null && menu.sections() != null) {
            for (PublicMenuSectionDto sec : menu.sections()) {
                if (sec.items() != null && !sec.items().isEmpty()) {
                    nonEmptySections.add(sec);
                }
            }
        }

        StringBuilder sb = new StringBuilder(msg(session, "bot.menu.title", r.name())).append("\n");
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        if (nonEmptySections.isEmpty()) {
            sb.append("\n").append(msg(session, "bot.menu.empty"));
        } else {
            int totalPages = nonEmptySections.size();
            int page = Math.max(0, Math.min(requestedPage, totalPages - 1));
            session.setMenuPage(page);

            PublicMenuSectionDto sec = nonEmptySections.get(page);
            sb.append("\n🔹 ").append(sec.name());
            if (totalPages > 1) {
                sb.append(" (").append(page + 1).append("/").append(totalPages).append(")");
            }
            sb.append("\n");
            for (PublicMenuItemDto item : sec.items()) {
                sb.append("• ").append(item.name())
                        .append(" — ").append(item.priceAmount()).append(" ").append(item.currency()).append("\n");
                if (item.description() != null && !item.description().isBlank()) {
                    sb.append("  ").append(item.description()).append("\n");
                }
            }

            if (totalPages > 1) {
                List<InlineKeyboardButton> navRow = new ArrayList<>();
                if (page > 0) {
                    navRow.add(button(msg(session, "bot.btn.prevPage"), "MENU_PAGE:" + r.id() + ":" + (page - 1)));
                }
                if (page < totalPages - 1) {
                    navRow.add(button(msg(session, "bot.btn.nextPage"), "MENU_PAGE:" + r.id() + ":" + (page + 1)));
                }
                if (!navRow.isEmpty()) {
                    rows.add(navRow);
                }
            }
        }

        rows.add(List.of(button(msg(session, "bot.btn.book"), "BOOK:" + r.id())));
        rows.add(List.of(button(msg(session, "bot.btn.back"), "REST:" + r.id())));
        sendText(chatId, sb.toString(), new InlineKeyboardMarkup(rows));
    }

    private void askPartySize(long chatId, ChatSession session) {
        List<InlineKeyboardButton> row1 = List.of(
                button("1", "PARTY:1"),
                button("2", "PARTY:2"),
                button("3", "PARTY:3")
        );
        List<InlineKeyboardButton> row2 = List.of(
                button("4", "PARTY:4"),
                button("5", "PARTY:5"),
                button("6", "PARTY:6")
        );
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(row1)
                .keyboardRow(row2)
                .keyboardRow(List.of(button(msg(session, "bot.btn.cancel"), "CANCEL")))
                .build();
        sendText(chatId, msg(session, "bot.book.askParty", session.getRestaurantName()), markup);
    }

    private void askBookingDate(long chatId, ChatSession session) {
        session.setStep(Step.BOOK_DATE);
        ZoneId zone = ZoneId.of(properties.getTimezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));

        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        List<InlineKeyboardButton> current = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            LocalDate d = today.plusDays(i);
            current.add(button(d.toString(), "DATE:" + d));
            if (current.size() == 2) {
                rows.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) {
            rows.add(current);
        }
        rows.add(List.of(button(msg(session, "bot.btn.cancel"), "CANCEL")));
        sendText(chatId, msg(session, "bot.book.askDate"), new InlineKeyboardMarkup(rows));
    }

    private void loadAndShowSlots(long chatId, ChatSession session, LocalDate date) {
        AvailabilityDto availability = apiClient.getAvailability(
                session.getRestaurantId(),
                date,
                session.getPartySize(),
                session.getLocale()
        );
        List<String> slots = availability != null && availability.slots() != null ? availability.slots() : List.of();
        if (slots.isEmpty()) {
            sendText(chatId, msg(session, "bot.book.noSlots", date.toString(), session.getPartySize()), null);
            askBookingDate(chatId, session);
            return;
        }

        session.setBookingDate(date);
        session.setAvailableSlots(slots);
        session.setStep(Step.BOOK_SLOT);

        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        List<InlineKeyboardButton> current = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            String timeLabel = formatSlotTime(slots.get(i));
            current.add(button(timeLabel, "SLOT:" + i));
            if (current.size() == 4) {
                rows.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) {
            rows.add(current);
        }
        rows.add(List.of(button(msg(session, "bot.btn.cancel"), "CANCEL")));

        sendText(
                chatId,
                msg(session, "bot.book.askSlot", date.toString(), session.getPartySize()),
                new InlineKeyboardMarkup(rows)
        );
    }

    private void sendPhonePrompt(long chatId, ChatSession session) {
        KeyboardButton shareBtn = new KeyboardButton(msg(session, "bot.btn.sharePhone"));
        shareBtn.setRequestContact(true);
        KeyboardRow row1 = new KeyboardRow(List.of(shareBtn));
        KeyboardRow row2 = new KeyboardRow(List.of(new KeyboardButton(msg(session, "bot.btn.cancel"))));

        ReplyKeyboardMarkup replyMarkup = new ReplyKeyboardMarkup(List.of(row1, row2));
        replyMarkup.setResizeKeyboard(true);
        replyMarkup.setOneTimeKeyboard(true);

        SendMessage sm = SendMessage.builder()
                .chatId(chatId)
                .text(msg(session, "bot.book.askPhone"))
                .replyMarkup(replyMarkup)
                .build();
        executeSafely(sm);
    }

    private void proceedToBookConsent(long chatId, ChatSession session, String phone) {
        session.setGuestPhone(phone.trim());
        session.setStep(Step.BOOK_CONSENT);
        sendRemoveReplyKeyboard(chatId, "👍");

        String formattedDateTime = formatSlotDateTime(session.getSelectedSlot());
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(button(msg(session, "bot.btn.consent"), "BOOK_CONFIRM")))
                .keyboardRow(List.of(button(msg(session, "bot.btn.declineConsent"), "CONSENT_DECLINE")))
                .build();

        sendText(
                chatId,
                msg(
                        session,
                        "bot.book.askConsent",
                        session.getRestaurantName(),
                        formattedDateTime,
                        session.getPartySize(),
                        session.getGuestName(),
                        session.getGuestPhone()
                ),
                markup
        );
    }

    private void submitGuestBooking(long chatId, long telegramUserId, ChatSession session) {
        if (session.getStep() != Step.BOOK_CONSENT || session.getSelectedSlot() == null) {
            return;
        }
        String idemKey = session.getIdempotencyKey() != null
                ? session.getIdempotencyKey()
                : UUID.randomUUID().toString();

        CreateGuestBookingRequest req = new CreateGuestBookingRequest(
                session.getRestaurantId(),
                session.getSelectedSlot(),
                session.getPartySize(),
                session.getGuestName(),
                session.getGuestPhone(),
                telegramUserId,
                true,
                "1.0"
        );

        BookingDto created = apiClient.createGuestBooking(req, idemKey, session.getLocale());
        log.info("Created guest booking id={} reference={} restaurantId={}",
                created.id(), created.reference(), created.restaurantId());

        String formattedTime = formatInstantInZone(created.startsAt());
        String restaurantName = session.getRestaurantName();
        session.resetFlow();

        sendText(
                chatId,
                msg(
                        session,
                        "bot.book.success",
                        created.reference(),
                        restaurantName,
                        created.tableLabel(),
                        formattedTime,
                        created.partySize()
                ),
                null
        );
        sendWelcome(chatId, session);
    }

    private void submitContactRequest(long chatId, long telegramUserId, ChatSession session) {
        if (session.getStep() != Step.CONTACT_CONSENT || session.getRestaurantId() == null) {
            return;
        }
        CreateContactRequestBody req = new CreateContactRequestBody(
                session.getContactName(),
                session.getContactPhone(),
                session.getContactEmail(),
                session.getContactMessage(),
                telegramUserId,
                true,
                "1.0"
        );
        ContactRequestDto saved = apiClient.createContactRequest(session.getRestaurantId(), req, session.getLocale());
        log.info("Created contact request id={} restaurantId={}", saved.id(), saved.restaurantId());

        String restaurantName = session.getRestaurantName();
        session.resetFlow();

        sendText(chatId, msg(session, "bot.contact.success", restaurantName), null);
        sendWelcome(chatId, session);
    }

    private String normalizePhoneInput(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().replaceAll("[\\s\\-()]", "");
        if (!cleaned.isEmpty() && !cleaned.startsWith("+") && Character.isDigit(cleaned.charAt(0))) {
            return "+" + cleaned;
        }
        return cleaned;
    }

    private InlineKeyboardMarkup cancelInlineMarkup(ChatSession session) {
        return InlineKeyboardMarkup.builder()
                .keyboardRow(List.of(button(msg(session, "bot.btn.cancel"), "CANCEL")))
                .build();
    }

    private InlineKeyboardButton button(String text, String callbackData) {
        return InlineKeyboardButton.builder()
                .text(text)
                .callbackData(callbackData)
                .build();
    }

    private String formatOpeningHours(List<OpeningHoursDto> hours, ChatSession session) {
        if (hours == null || hours.isEmpty()) {
            return msg(session, "bot.hours.closed");
        }
        OpeningHoursDto first = hours.get(0);
        String opens = first.opensAt() != null && first.opensAt().length() >= 5 ? first.opensAt().substring(0, 5) : first.opensAt();
        String closes = first.closesAt() != null && first.closesAt().length() >= 5 ? first.closesAt().substring(0, 5) : first.closesAt();
        return opens + " – " + closes;
    }

    private String formatSlotTime(String slotIso) {
        try {
            return OffsetDateTime.parse(slotIso).format(DISPLAY_TIME);
        } catch (Exception e) {
            return slotIso;
        }
    }

    private String formatSlotDateTime(String slotIso) {
        try {
            return OffsetDateTime.parse(slotIso).format(DISPLAY_DATE_TIME);
        } catch (Exception e) {
            return slotIso;
        }
    }

    private String formatInstantInZone(Instant instant) {
        if (instant == null) return "";
        return instant.atZone(ZoneId.of(properties.getTimezone())).format(DISPLAY_DATE_TIME);
    }

    private String msg(ChatSession session, String key, Object... args) {
        Locale loc = "en".equalsIgnoreCase(session.getLocale()) ? Locale.ENGLISH : Locale.forLanguageTag("ru");
        return messages.getMessage(key, args, key, loc);
    }

    private void sendText(long chatId, String text, InlineKeyboardMarkup markup) {
        SendMessage.SendMessageBuilder builder = SendMessage.builder()
                .chatId(chatId)
                .text(text);
        if (markup != null) {
            builder.replyMarkup(markup);
        }
        executeSafely(builder.build());
    }

    private void sendRemoveReplyKeyboard(long chatId, String text) {
        ReplyKeyboardRemove remove = new ReplyKeyboardRemove(true);
        SendMessage sm = SendMessage.builder()
                .chatId(chatId)
                .text(text)
                .replyMarkup(remove)
                .build();
        executeSafely(sm);
    }

    private void ackCallback(String callbackId) {
        try {
            answerCallback(AnswerCallbackQuery.builder().callbackQueryId(callbackId).build());
        } catch (TelegramApiException ignored) {
        }
    }

    private void executeSafely(SendMessage message) {
        try {
            sendTelegramMessage(message);
        } catch (TelegramApiException e) {
            log.warn("Failed to send Telegram message: {}", e.getClass().getSimpleName());
        }
    }

    protected void sendTelegramMessage(SendMessage message) throws TelegramApiException {
        execute(message);
    }

    protected void answerCallback(AnswerCallbackQuery callback) throws TelegramApiException {
        execute(callback);
    }

    private Long extractChatId(Update update) {
        if (update.hasMessage()) {
            return update.getMessage().getChatId();
        }
        if (update.hasCallbackQuery() && update.getCallbackQuery().getMessage() != null) {
            return update.getCallbackQuery().getMessage().getChatId();
        }
        return null;
    }
}
