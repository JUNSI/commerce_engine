package com.deepcommerce.platform.consumer;

/** Invalid envelope/scope or conflicting identity: never automatically retry unchanged input. */
public final class InvalidInboxEventException extends IllegalArgumentException {
    public InvalidInboxEventException(String message) { super(message); }
    public InvalidInboxEventException(String message, Throwable cause) { super(message, cause); }
}
