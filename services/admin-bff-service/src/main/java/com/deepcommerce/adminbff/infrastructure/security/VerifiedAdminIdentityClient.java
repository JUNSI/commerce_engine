package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

@Component
final class VerifiedAdminIdentityClient {
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final int MAX_AUTHORIZATION_LENGTH = 16 * 1024;
    private final URI verifierEndpoint;
    private final ObjectMapper mapper;
    private final RestClient client;

    VerifiedAdminIdentityClient(@Value("${ce.identity.admin-verifier-url:}") String endpoint,
                                Environment environment, ObjectMapper mapper) {
        this.mapper = mapper;
        verifierEndpoint = endpoint.isBlank() ? null : IdentityEndpoint.requireTrustedUri(endpoint, environment);
        var transport = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var requests = new JdkClientHttpRequestFactory(transport);
        requests.setReadTimeout(Duration.ofSeconds(2));
        client = RestClient.builder().requestFactory(requests).build();
    }

    UserContext authenticate(String authorization) {
        if (authorization == null || authorization.length() > MAX_AUTHORIZATION_LENGTH
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                || authorization.substring(7).isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (verifierEndpoint == null) {
            throw unavailable();
        }
        try {
            return client.post().uri(verifierEndpoint).header(HttpHeaders.AUTHORIZATION, authorization)
                    .exchange((request, response) -> {
                        var status = response.getStatusCode();
                        if (!HttpStatus.OK.equals(status) && !HttpStatus.UNAUTHORIZED.equals(status)) {
                            throw unavailable();
                        }
                        byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                        if (bytes.length > MAX_RESPONSE_BYTES) {
                            throw unavailable();
                        }
                        return decode(mapper.readTree(bytes), status.value());
                    });
        } catch (RestClientException e) {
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
        return UserContext.builder().userId(subject.textValue())
                .username(result.path("username").textValue())
                .roles(strings(result.path("roles")))
                .storeScope(strings(result.path("store_scope")))
                .channelScope(strings(result.path("channel_scope")))
                .brandScope(strings(result.path("brand_scope")))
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
