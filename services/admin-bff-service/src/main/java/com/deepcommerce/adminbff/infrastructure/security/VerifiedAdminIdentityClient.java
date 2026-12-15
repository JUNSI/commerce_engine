package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.IdentityVerificationHttpClient;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Component
public final class VerifiedAdminIdentityClient {
    private static final int MAX_AUTHORIZATION_LENGTH = 16 * 1024;
    private final URI verifierEndpoint;
    private final ObjectMapper mapper;
    private final IdentityVerificationHttpClient client = new IdentityVerificationHttpClient();

    VerifiedAdminIdentityClient(@Value("${ce.identity.admin-verifier-url:}") String endpoint,
                                Environment environment, ObjectMapper mapper) {
        this.mapper = mapper;
        verifierEndpoint = endpoint.isBlank() ? null : IdentityEndpoint.requireTrustedUri(endpoint, environment);
    }

    public UserContext authenticate(String authorization) {
        if (authorization == null || authorization.length() > MAX_AUTHORIZATION_LENGTH
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                || authorization.indexOf(',') >= 0 || authorization.substring(7).isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (verifierEndpoint == null) {
            throw unavailable();
        }
        var response = client.verify(verifierEndpoint, authorization).orElseThrow(VerifiedAdminIdentityClient::unavailable);
        if (response.status() != 200 && response.status() != 401) {
            throw unavailable();
        }
        try {
            JsonNode result = mapper.readerFor(JsonNode.class)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(response.body());
            return decode(result, response.status());
        } catch (IOException failure) {
            throw unavailable();
        }
    }

    private UserContext decode(JsonNode result, int status) {
        if (result == null || !result.isObject() || !result.path("active").isBoolean()) {
            throw unavailable();
        }
        if (status == 401 && !result.path("active").booleanValue()) {
            String reason = result.path("error").asText();
            if ("IDENTITY_UNAVAILABLE".equals(reason) || "IDENTITY_MISCONFIGURED".equals(reason)) {
                throw unavailable();
            }
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (status != 200 || !result.path("active").booleanValue()) {
            throw unavailable();
        }
        JsonNode subject = result.path("sub");
        if (!subject.isTextual() || subject.textValue().isBlank()) {
            throw unavailable();
        }
        var scope = result.path(AdminActiveScope.VERIFIED_FIELD);
        return UserContext.builder().userId(subject.textValue())
                .username(result.path("username").textValue())
                .roles(strings(result.path("roles")))
                .storeScope(strings(result.path("store_scope")))
                .channelScope(strings(result.path("channel_scope")))
                .brandScope(strings(result.path("brand_scope")))
                .activeTransactionScope(scope.isObject()
                        ? AdminActiveScope.decode(mapper.convertValue(scope, Map.class)).orElse(null) : null)
                .build();
    }

    private Set<String> strings(JsonNode array) {
        if (!array.isArray()) {
            throw unavailable();
        }
        Set<String> result = new HashSet<>();
        for (JsonNode value : array) {
            if (!value.isTextual() || value.textValue().isBlank()) {
                throw unavailable();
            }
            result.add(value.textValue());
        }
        return Set.copyOf(result);
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Identity verification unavailable");
    }
}
