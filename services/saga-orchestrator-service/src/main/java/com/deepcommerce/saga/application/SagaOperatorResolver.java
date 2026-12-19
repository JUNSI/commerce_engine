package com.deepcommerce.saga.application;

import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Resolves the governance operator from authenticated context when available:
 * verified JWT principal -> gateway identity headers -> explicit request body operator
 * (backward compatibility). Never hardcodes an admin operator.
 */
@Slf4j
@Component
public class SagaOperatorResolver {

    @Value("${ce.auth.hmac-secret:${CE_AUTH_HMAC_SECRET:}}")
    private String hmacSecret;

    @Value("${ce.auth.issuer:${CE_AUTH_ISSUER:ce-local-dev}}")
    private String issuer;

    private JwtVerifier verifier;

    @PostConstruct
    void init() {
        if (hmacSecret != null && !hmacSecret.isBlank()) {
            verifier = JwtVerifier.builder()
                .hmacSecret(hmacSecret)
                .issuer(issuer)
                .requireMfa(false)
                .requireTenant(false)
                .clockSkew(java.time.Duration.ofSeconds(30))
                .build();
        }
    }

    public String resolve(HttpServletRequest request, Map<String, Object> body) {
        String authorization = request != null ? request.getHeader("Authorization") : null;
        if (authorization != null && !authorization.isBlank()) {
            if (verifier == null) {
                throw SagaApiException.unauthorized(
                    "Authentication token cannot be verified: saga orchestrator signing secret is not configured");
            }
            try {
                JwtVerifier.VerifiedToken token = verifier.verify(authorization);
                String identity = token.username() != null && !token.username().isBlank()
                    ? token.username() : token.subject();
                if (identity != null && !identity.isBlank()) {
                    return identity;
                }
            } catch (JwtVerificationException e) {
                throw SagaApiException.unauthorized("Invalid authentication token: " + e.code());
            }
        }
        if (request != null) {
            String header = firstHeader(request, "X-User-Id", "X-Username", "X-Operator");
            if (header != null) return header;
        }
        if (body != null) {
            Object operator = body.get("operator");
            if (operator instanceof String operatorText && !operatorText.isBlank()) return operatorText.trim();
            Object user = body.get("user");
            if (user instanceof String userText && !userText.isBlank()) return userText.trim();
        }
        return null;
    }

    private String firstHeader(HttpServletRequest request, String... names) {
        for (String name : names) {
            String value = request.getHeader(name);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
