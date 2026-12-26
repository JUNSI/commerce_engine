package com.deepcommerce.platform.consumer;

/** Explicit local-handler transient failure. It grants retry, never business success or remote authorization. */
public final class RetryableInboxException extends RuntimeException {
    public RetryableInboxException(String message) { super(message); }
    public RetryableInboxException(String message, Throwable cause) { super(message, cause); }
}
