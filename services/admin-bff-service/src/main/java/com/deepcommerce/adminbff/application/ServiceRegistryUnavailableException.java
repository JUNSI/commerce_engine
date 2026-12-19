package com.deepcommerce.adminbff.application;

/**
 * Raised when the service registry file is missing, unreadable or misconfigured.
 * Mapped to HTTP 503 by the admin BFF exception handler.
 */
public class ServiceRegistryUnavailableException extends RuntimeException {
    public ServiceRegistryUnavailableException(String message) {
        super(message);
    }
}
