package com.deepcommerce.adminbff.infrastructure.client;

/**
 * Raised when an external domain dependency (gRPC or HTTP) is unavailable.
 * Callers must surface a structured 503 instead of fabricating an empty success result.
 */
public class ExternalDependencyUnavailableException extends RuntimeException {
    private final String dependency;

    public ExternalDependencyUnavailableException(String dependency, String message, Throwable cause) {
        super(message, cause);
        this.dependency = dependency;
    }

    public ExternalDependencyUnavailableException(String dependency, String message) {
        super(message);
        this.dependency = dependency;
    }

    public String getDependency() {
        return dependency;
    }
}
