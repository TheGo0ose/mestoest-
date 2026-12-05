package com.tablemint.bot.telegram;

import com.tablemint.bot.client.ApiDtos.*;
import com.tablemint.bot.client.ApiProblemException;
import com.tablemint.bot.client.TableMintApiClient;
import com.tablemint.bot.config.BotProperties;
import com.tablemint.bot.session.ChatSession;
import com.tablemint.bot.session.ChatSessionStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Chat;
import org.telegram.telegrambots.meta.api.objects.Contact;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TableMintTelegramBotTest {

    private static final long CHAT_ID = 100500L;
    private static final long TG_USER_ID = 777888L;
    private static final UUID REST_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    private TableMintApiClient apiClient;
    private ChatSessionStore sessionStore;
    private TestableTelegramBot bot;

    static class TestableTelegramBot extends TableMintTelegramBot {
        final List<SendMessage> sentMessages = new ArrayList<>();
        final List<AnswerCallbackQuery> answeredCallbacks = new ArrayList<>();

        TestableTelegramBot(
                BotProperties properties,
                TableMintApiClient apiClient,
                ChatSessionStore sessionStore,
                ReloadableResourceBundleMessageSource messageSource,
                Clock clock
        ) {
            super(properties, apiClient, sessionStore, messageSource, clock);
        }

        @Override
        protected void sendTelegramMessage(SendMessage message) {
            sentMessages.add(message);
        }

        @Override
        protected void answerCallback(AnswerCallbackQuery callback) {
            answeredCallbacks.add(callback);
        }
    }

    @BeforeEach
    void setUp() {
        BotProperties props = new BotProperties();
        props.getTelegram().setToken("test-token");
        props.getTelegram().setUsername("tablemint_test_bot");
        props.setDefaultLocale("ru");
        props.setTimezone("Asia/Bishkek");

        apiClient = mock(TableMintApiClient.class);
        sessionStore = new ChatSessionStore(props);

        ReloadableResourceBundleMessageSource ms = new ReloadableResourceBundleMessageSource();
        ms.setBasename("classpath:messages");
        ms.setDefaultEncoding(StandardCharsets.UTF_8.name());
        ms.setFallbackToSystemLocale(false);

        Clock fixedClock = Clock.fixed(Instant.parse("2026-11-26T10:00:00Z"), ZoneOffset.UTC);
        bot = new TestableTelegramBot(props, apiClient, sessionStore, ms, fixedClock);
    }

    @Test
    @DisplayName("US-P16 / B12: /start asks language first, remembers choice, then shows main menu; /help and /cancel work")
    void startLanguageSelectionHelpAndCancel() {
        bot.onUpdateReceived(textUpdate("/start"));
        assertEquals(1, bot.sentMessages.size());
        SendMessage langPrompt = bot.sentMessages.get(0);
        assertTrue(extractCallbackData(langPrompt).containsAll(List.of("LANG:ru", "LANG:en")));

        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("LANG:en"));
        assertEquals(2, bot.sentMessages.size());
        assertTrue(bot.sentMessages.get(0).getText().contains("English"));
        SendMessage mainMenu = bot.sentMessages.get(1);
        assertTrue(extractCallbackData(mainMenu).containsAll(List.of("MAIN_MENUS", "MAIN_BOOK", "MAIN_CONTACT", "RESTAURANTS")));

        // Subsequent /start remembers language without asking again
        bot.sentMessages.clear();
        bot.onUpdateReceived(textUpdate("/start"));
        assertEquals(1, bot.sentMessages.size());
        assertTrue(bot.sentMessages.get(0).getText().contains("Welcome to TableMint"));

        // /help shows help message
        bot.sentMessages.clear();
        bot.onUpdateReceived(textUpdate("/help"));
        assertEquals(1, bot.sentMessages.size());
        assertTrue(bot.sentMessages.get(0).getText().contains("/cancel"));

        // /cancel from an active step resets to IDLE
        ChatSession session = sessionStore.getOrCreate(CHAT_ID);
        session.setStep(ChatSession.Step.BOOK_NAME);
        bot.sentMessages.clear();
        bot.onUpdateReceived(textUpdate("/cancel"));
        assertEquals(ChatSession.Step.IDLE, session.getStep());
        assertEquals(2, bot.sentMessages.size());
        assertTrue(bot.sentMessages.get(0).getText().contains("Action cancelled"));
    }

    @Test
    @DisplayName("US-P16 / B12: Menu browsing paginates across non-empty sections")
    void menuSectionPagination() {
        sessionStore.getOrCreate(CHAT_ID).setLocale("ru");
        sessionStore.getOrCreate(CHAT_ID).setLanguageSelected(true);

        when(apiClient.getRestaurant(eq(REST_ID), eq("ru"))).thenReturn(sampleRestaurant());
        when(apiClient.getMenu(eq(REST_ID), eq("ru"))).thenReturn(new PublicMenuDto(List.of(
                new PublicMenuSectionDto(UUID.randomUUID(), "Салаты", List.of(
                        new PublicMenuItemDto(UUID.randomUUID(), "Цезарь", "С курицей", "450.00", "KGS")
                )),
                new PublicMenuSectionDto(UUID.randomUUID(), "Горячее", List.of(
                        new PublicMenuItemDto(UUID.randomUUID(), "Бешбармак", "Традиционный", "720.00", "KGS")
                ))
        )));

        bot.onUpdateReceived(callbackUpdate("MENU:" + REST_ID));
        assertEquals(1, bot.sentMessages.size());
        SendMessage page0 = bot.sentMessages.get(0);
        assertTrue(page0.getText().contains("Салаты (1/2)"));
        assertFalse(page0.getText().contains("Бешбармак"));
        assertTrue(extractCallbackData(page0).contains("MENU_PAGE:" + REST_ID + ":1"));

        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("MENU_PAGE:" + REST_ID + ":1"));
        assertEquals(1, bot.sentMessages.size());
        SendMessage page1 = bot.sentMessages.get(0);
        assertTrue(page1.getText().contains("Горячее (2/2)"));
        assertTrue(page1.getText().contains("Бешбармак"));
        assertTrue(extractCallbackData(page1).contains("MENU_PAGE:" + REST_ID + ":0"));
    }

    @Test
    @DisplayName("US-P17 / B12: Contact request flow sends telegramUserId on consent and saves nothing on decline")
    void contactRequestConsentAndDecline() {
        ChatSession session = sessionStore.getOrCreate(CHAT_ID);
        session.setLocale("ru");
        session.setLanguageSelected(true);

        when(apiClient.getRestaurant(eq(REST_ID), eq("ru"))).thenReturn(sampleRestaurant());
        when(apiClient.createContactRequest(eq(REST_ID), any(CreateContactRequestBody.class), eq("ru")))
                .thenReturn(new ContactRequestDto(UUID.randomUUID(), REST_ID, "NEW", Instant.now()));

        // Flow 1: Decline consent -> API not called
        bot.onUpdateReceived(callbackUpdate("CONTACT:" + REST_ID));
        bot.onUpdateReceived(textUpdate("Азамат"));
        bot.onUpdateReceived(textUpdate("azamat@example.kg"));
        bot.onUpdateReceived(textUpdate("Есть ли отдельный зал на 10 человек?"));
        assertEquals(ChatSession.Step.CONTACT_CONSENT, session.getStep());

        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("CONSENT_DECLINE"));
        verify(apiClient, never()).createContactRequest(any(), any(), any());
        assertEquals(ChatSession.Step.IDLE, session.getStep());
        assertTrue(bot.sentMessages.get(0).getText().contains("Согласие не предоставлено"));

        // Flow 2: Confirm consent -> API called with telegramUserId
        bot.onUpdateReceived(callbackUpdate("CONTACT:" + REST_ID));
        bot.onUpdateReceived(textUpdate("Азамат"));
        bot.onUpdateReceived(textUpdate("996 555 123 456"));
        bot.onUpdateReceived(textUpdate("Можно ли с детской коляской?"));
        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("CONTACT_CONFIRM"));

        ArgumentCaptor<CreateContactRequestBody> captor = ArgumentCaptor.forClass(CreateContactRequestBody.class);
        verify(apiClient).createContactRequest(eq(REST_ID), captor.capture(), eq("ru"));
        CreateContactRequestBody sent = captor.getValue();
        assertEquals("Азамат", sent.name());
        assertEquals("+996555123456", sent.phone());
        assertNull(sent.email());
        assertEquals(TG_USER_ID, sent.telegramUserId());
        assertTrue(sent.consentAccepted());
        assertTrue(bot.sentMessages.get(0).getText().contains("Ваше сообщение отправлено"));
    }

    @Test
    @DisplayName("US-P18 / B13: Guest booking flow normalizes Telegram Contact phone, sends Idempotency-Key, and recovers from 409 & 400")
    void guestBookingFlowAndErrorRecovery() {
        ChatSession session = sessionStore.getOrCreate(CHAT_ID);
        session.setLocale("en");
        session.setLanguageSelected(true);

        when(apiClient.getRestaurant(eq(REST_ID), eq("en"))).thenReturn(sampleRestaurant());
        when(apiClient.getAvailability(eq(REST_ID), eq(LocalDate.of(2026, 11, 27)), eq(2), eq("en")))
                .thenReturn(new AvailabilityDto(
                        LocalDate.of(2026, 11, 27),
                        2,
                        List.of("2026-11-27T18:00:00+06:00", "2026-11-27T19:00:00+06:00")
                ));

        bot.onUpdateReceived(callbackUpdate("BOOK:" + REST_ID));
        bot.onUpdateReceived(callbackUpdate("PARTY:2"));
        bot.onUpdateReceived(callbackUpdate("DATE:2026-11-27"));
        bot.onUpdateReceived(callbackUpdate("SLOT:0"));
        assertEquals(ChatSession.Step.BOOK_NAME, session.getStep());
        String idemKey = session.getIdempotencyKey();
        assertNotNull(idemKey);

        bot.onUpdateReceived(textUpdate("Aidana"));
        assertEquals(ChatSession.Step.BOOK_PHONE, session.getStep());

        // Share Telegram Contact without leading '+'
        bot.onUpdateReceived(contactUpdate("996555987654"));
        assertEquals(ChatSession.Step.BOOK_CONSENT, session.getStep());
        assertEquals("+996555987654", session.getGuestPhone());

        // First attempt returns 400 VALIDATION_FAILED on guestPhone -> returns to BOOK_PHONE
        when(apiClient.createGuestBooking(any(), eq(idemKey), eq("en")))
                .thenThrow(new ApiProblemException(
                        400,
                        "VALIDATION_FAILED",
                        "Validation failed",
                        Map.of("guestPhone", "Phone must match E.164")
                ))
                .thenThrow(new ApiProblemException(
                        409,
                        "BOOKING_NO_AVAILABILITY",
                        "No tables available for the selected time"
                ))
                .thenReturn(new BookingDto(
                        UUID.randomUUID(),
                        "TM-ABCD2345",
                        REST_ID,
                        UUID.randomUUID(),
                        "T1",
                        2,
                        Instant.parse("2026-11-27T13:00:00Z"),
                        Instant.parse("2026-11-27T14:30:00Z"),
                        "CONFIRMED",
                        "TELEGRAM"
                ));

        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("BOOK_CONFIRM"));
        assertEquals(ChatSession.Step.BOOK_PHONE, session.getStep());
        assertTrue(bot.sentMessages.get(0).getText().contains("Phone must match E.164"));

        // Re-enter valid phone -> BOOK_CONSENT -> second attempt hits 409 BOOKING_NO_AVAILABILITY -> reloads slots
        bot.onUpdateReceived(textUpdate("+996555987654"));
        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("BOOK_CONFIRM"));
        assertEquals(ChatSession.Step.BOOK_SLOT, session.getStep());
        assertTrue(bot.sentMessages.get(0).getText().contains("No tables available"));

        // Pick second slot and complete booking
        bot.onUpdateReceived(callbackUpdate("SLOT:1"));
        String secondIdemKey = session.getIdempotencyKey();
        when(apiClient.createGuestBooking(any(), eq(secondIdemKey), eq("en")))
                .thenReturn(new BookingDto(
                        UUID.randomUUID(),
                        "TM-ABCD2345",
                        REST_ID,
                        UUID.randomUUID(),
                        "T2",
                        2,
                        Instant.parse("2026-11-27T13:00:00Z"),
                        Instant.parse("2026-11-27T14:30:00Z"),
                        "CONFIRMED",
                        "TELEGRAM"
                ));
        bot.onUpdateReceived(textUpdate("Aidana"));
        bot.onUpdateReceived(textUpdate("+996555987654"));
        bot.sentMessages.clear();
        bot.onUpdateReceived(callbackUpdate("BOOK_CONFIRM"));

        assertEquals(ChatSession.Step.IDLE, session.getStep());
        assertTrue(bot.sentMessages.get(0).getText().contains("TM-ABCD2345"));
    }

    @Test
    @DisplayName("AI Concierge flow calls /assistant/chat and returns booking link and BOOK:<id> inline button")
    void aiConciergeRecommendsVenueWithBookingLink() {
        ChatSession session = sessionStore.getOrCreate(CHAT_ID);
        session.setLocale("ru");
        session.setLanguageSelected(true);

        when(apiClient.chatWithAssistant(any(AssistantChatRequest.class), eq("ru")))
                .thenReturn(new AssistantChatResponse(
                        "Советую «Arzu» — свободные столики есть на 19:00.",
                        "stub",
                        List.of(new AssistantRecommendationDto(
                                REST_ID,
                                "Arzu",
                                "Бишкек",
                                "пр. Чуй, 110",
                                "+996555000111",
                                "4 стол. (до 6 гост. за столом): A1 (2 м.), B1 (4 м.)",
                                "Уютный ресторан",
                                List.of("19:00", "19:30"),
                                "http://localhost:3000/ru/restaurants/" + REST_ID,
                                "http://localhost:3000/ru/restaurants/" + REST_ID + "/book?date=2026-12-03&guests=2"
                        ))
                ));

        bot.onUpdateReceived(callbackUpdate("AI_CHAT"));
        assertEquals(ChatSession.Step.AI_CHAT, session.getStep());

        bot.sentMessages.clear();
        bot.onUpdateReceived(textUpdate("Хочу уютный ужин в Бишкеке"));
        assertEquals(1, bot.sentMessages.size());
        SendMessage reply = bot.sentMessages.get(0);
        assertTrue(reply.getText().contains("Arzu"));
        assertTrue(reply.getText().contains("/book?date=2026-12-03&guests=2"));
        assertTrue(extractCallbackData(reply).contains("BOOK:" + REST_ID));
    }

    private RestaurantDetailDto sampleRestaurant() {
        return new RestaurantDetailDto(
                REST_ID,
                "Arzu",
                "Бишкек",
                "Уютный ресторан",
                "О заведении",
                "пр. Чуй, 110",
                "+996555000111",
                "Asia/Bishkek",
                90,
                30,
                List.of(new OpeningHoursDto(1, "10:00:00", "22:00:00"))
        );
    }

    private Update textUpdate(String text) {
        Chat chat = new Chat();
        chat.setId(CHAT_ID);
        User user = new User();
        user.setId(TG_USER_ID);
        Message msg = new Message();
        msg.setChat(chat);
        msg.setFrom(user);
        msg.setText(text);
        Update u = new Update();
        u.setMessage(msg);
        return u;
    }

    private Update contactUpdate(String phoneNumber) {
        Chat chat = new Chat();
        chat.setId(CHAT_ID);
        User user = new User();
        user.setId(TG_USER_ID);
        Contact contact = new Contact();
        contact.setPhoneNumber(phoneNumber);
        Message msg = new Message();
        msg.setChat(chat);
        msg.setFrom(user);
        msg.setContact(contact);
        Update u = new Update();
        u.setMessage(msg);
        return u;
    }

    private Update callbackUpdate(String data) {
        Chat chat = new Chat();
        chat.setId(CHAT_ID);
        Message msg = new Message();
        msg.setChat(chat);
        User user = new User();
        user.setId(TG_USER_ID);
        CallbackQuery cb = new CallbackQuery();
        cb.setId("cb-1");
        cb.setFrom(user);
        cb.setMessage(msg);
        cb.setData(data);
        Update u = new Update();
        u.setCallbackQuery(cb);
        return u;
    }

    private List<String> extractCallbackData(SendMessage sm) {
        List<String> out = new ArrayList<>();
        if (sm.getReplyMarkup() instanceof InlineKeyboardMarkup ikm && ikm.getKeyboard() != null) {
            for (List<InlineKeyboardButton> row : ikm.getKeyboard()) {
                for (InlineKeyboardButton btn : row) {
                    if (btn.getCallbackData() != null) {
                        out.add(btn.getCallbackData());
                    }
                }
            }
        }
        return out;
    }
}
