package com.deepcommerce.configuration.application.service;

/**
 * Raised when a signed policy snapshot fails signature, hash, expiry or
 * revocation verification.
 */
public class PolicyVerificationException extends RuntimeException {
    public PolicyVerificationException(String message) {
        super(message);
    }

    public PolicyVerificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
