package com.tablemint.bot.session;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class ChatSession {

    public enum Step {
        IDLE,
        BOOK_PARTY_SIZE,
        BOOK_DATE,
        BOOK_SLOT,
        BOOK_NAME,
        BOOK_PHONE,
        BOOK_CONSENT,
        CONTACT_NAME,
        CONTACT_INFO,
        CONTACT_MESSAGE,
        CONTACT_CONSENT,
        AI_CHAT
    }

    private String locale;
    private boolean languageSelected;
    private Step step = Step.IDLE;

    private UUID restaurantId;
    private String restaurantName;
    private int menuPage;

    // Booking draft
    private int partySize;
    private LocalDate bookingDate;
    private List<String> availableSlots = new ArrayList<>();
    private String selectedSlot;
    private String guestName;
    private String guestPhone;
    private String idempotencyKey;

    // Contact request draft
    private String contactName;
    private String contactPhone;
    private String contactEmail;
    private String contactMessage;

    public ChatSession(String defaultLocale) {
        this.locale = defaultLocale != null ? defaultLocale : "ru";
    }

    public void resetFlow() {
        this.step = Step.IDLE;
        this.menuPage = 0;
        this.availableSlots = new ArrayList<>();
        this.selectedSlot = null;
        this.guestName = null;
        this.guestPhone = null;
        this.idempotencyKey = null;
        this.contactName = null;
        this.contactPhone = null;
        this.contactEmail = null;
        this.contactMessage = null;
    }

    public boolean isLanguageSelected() {
        return languageSelected;
    }

    public void setLanguageSelected(boolean languageSelected) {
        this.languageSelected = languageSelected;
    }

    public int getMenuPage() {
        return menuPage;
    }

    public void setMenuPage(int menuPage) {
        this.menuPage = Math.max(0, menuPage);
    }

    public String getLocale() {
        return locale;
    }

    public void setLocale(String locale) {
        this.locale = locale;
    }

    public Step getStep() {
        return step;
    }

    public void setStep(Step step) {
        this.step = step;
    }

    public UUID getRestaurantId() {
        return restaurantId;
    }

    public void setRestaurantId(UUID restaurantId) {
        this.restaurantId = restaurantId;
    }

    public String getRestaurantName() {
        return restaurantName;
    }

    public void setRestaurantName(String restaurantName) {
        this.restaurantName = restaurantName;
    }

    public int getPartySize() {
        return partySize;
    }

    public void setPartySize(int partySize) {
        this.partySize = partySize;
    }

    public LocalDate getBookingDate() {
        return bookingDate;
    }

    public void setBookingDate(LocalDate bookingDate) {
        this.bookingDate = bookingDate;
    }

    public List<String> getAvailableSlots() {
        return availableSlots;
    }

    public void setAvailableSlots(List<String> availableSlots) {
        this.availableSlots = availableSlots != null ? new ArrayList<>(availableSlots) : new ArrayList<>();
    }

    public String getSelectedSlot() {
        return selectedSlot;
    }

    public void setSelectedSlot(String selectedSlot) {
        this.selectedSlot = selectedSlot;
    }

    public String getGuestName() {
        return guestName;
    }

    public void setGuestName(String guestName) {
        this.guestName = guestName;
    }

    public String getGuestPhone() {
        return guestPhone;
    }

    public void setGuestPhone(String guestPhone) {
        this.guestPhone = guestPhone;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getContactName() {
        return contactName;
    }

    public void setContactName(String contactName) {
        this.contactName = contactName;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public void setContactPhone(String contactPhone) {
        this.contactPhone = contactPhone;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getContactMessage() {
        return contactMessage;
    }

    public void setContactMessage(String contactMessage) {
        this.contactMessage = contactMessage;
    }
}
