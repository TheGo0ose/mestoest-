package com.tablemint.common.error;

import java.util.Collections;
import java.util.Map;

public class DomainException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Object[] messageArgs;
    private final Map<String, String> fieldErrors;

    public DomainException(ErrorCode errorCode, Object... messageArgs) {
        super(errorCode.name());
        this.errorCode = errorCode;
        this.messageArgs = messageArgs != null ? messageArgs : new Object[0];
        this.fieldErrors = Collections.emptyMap();
    }

    private DomainException(ErrorCode errorCode, Map<String, String> fieldErrors, Object... messageArgs) {
        super(errorCode.name());
        this.errorCode = errorCode;
        this.messageArgs = messageArgs != null ? messageArgs : new Object[0];
        this.fieldErrors = fieldErrors != null ? Map.copyOf(fieldErrors) : Collections.emptyMap();
    }

    public static DomainException withFieldErrors(ErrorCode errorCode, Map<String, String> fieldErrors, Object... messageArgs) {
        return new DomainException(errorCode, fieldErrors, messageArgs);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object[] getMessageArgs() {
        return messageArgs;
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
