package com.tablemint.bot.client;

import java.util.Collections;
import java.util.Map;

public class ApiProblemException extends RuntimeException {

    private final int status;
    private final String code;
    private final String localizedTitle;
    private final Map<String, String> fieldErrors;

    public ApiProblemException(int status, String code, String localizedTitle) {
        this(status, code, localizedTitle, Collections.emptyMap());
    }

    public ApiProblemException(int status, String code, String localizedTitle, Map<String, String> fieldErrors) {
        super(code + " (" + status + ")");
        this.status = status;
        this.code = code;
        this.localizedTitle = localizedTitle;
        this.fieldErrors = fieldErrors != null ? Map.copyOf(fieldErrors) : Collections.emptyMap();
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public String getLocalizedTitle() {
        return localizedTitle;
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
