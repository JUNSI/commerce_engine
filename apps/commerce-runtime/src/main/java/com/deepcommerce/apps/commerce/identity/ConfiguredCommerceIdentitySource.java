package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityConfiguration.Authority;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Uses deployed public key material and the existing online auth-forwarder verification response. */
final class ConfiguredCommerceIdentitySource implements CommerceIdentitySource {
    private static final int MAX_KEYS_BYTES = 100_000;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    private final Snapshot snapshot;
    private final Map<Binding, URI> verifiers;
    private final ObjectMapper mapper;
    private final RestClient client;

    ConfiguredCommerceIdentitySource(List<Authority> authorities, Environment environment, ObjectMapper mapper) {
        if (authorities == null || authorities.isEmpty()) {
            throw new IllegalArgumentException("Commerce identity requires explicit authorities when enabled");
        }
        var bindings = new ArrayList<Binding>();
        var endpoints = new HashMap<Binding, URI>();
        for (Authority authority : authorities) {
            var issuer = IdentityEndpoint.requireTrustedUri(authority.issuer(), environment);
            var verifier = IdentityEndpoint.requireTrustedUri(authority.verifierUrl(), environment);
            var binding = new Binding(authority.tenantId(), authority.kind(), issuer.toString(),
                    authority.audience(), trustedPublicKeys(authority.publicJwksFile()));
            bindings.add(binding);
            endpoints.put(binding, verifier);
        }
        snapshot = new Snapshot(bindings);
        verifiers = Map.copyOf(endpoints);
        this.mapper = mapper;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofSeconds(2));
        client = RestClient.builder().requestFactory(requests).build();
    }

    @Override
    public Optional<Snapshot> activeSnapshot() {
        return Optional.of(snapshot);
    }

    @Override
    public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
        URI endpoint = verifiers.get(binding);
        if (endpoint == null) {
            return TokenStatus.UNAVAILABLE;
        }
        try {
            return client.post().uri(endpoint).header(HttpHeaders.AUTHORIZATION, authorization)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status != 200 && status != 401) {
                            return TokenStatus.UNAVAILABLE;
                        }
                        byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                        if (bytes.length > MAX_RESPONSE_BYTES) {
                            return TokenStatus.UNAVAILABLE;
                        }
                        var identity = mapper.readTree(bytes);
                        if (identity == null || !identity.isObject() || !identity.path("active").isBoolean()) {
                            return TokenStatus.UNAVAILABLE;
                        }
                        boolean active = identity.path("active").booleanValue();
                        if (status == 200 && active && verifiedSubject.equals(identity.path("sub").textValue())) {
                            return TokenStatus.ACTIVE;
                        }
                        String reason = identity.path("error").textValue();
                        if (status == 401 && !active && reason != null && !reason.isBlank()
                                && !"IDENTITY_UNAVAILABLE".equals(reason) && !"IDENTITY_MISCONFIGURED".equals(reason)) {
                            return TokenStatus.REVOKED;
                        }
                        return TokenStatus.UNAVAILABLE;
                    });
        } catch (RestClientException failure) {
            return TokenStatus.UNAVAILABLE;
        }
    }

    private static JWKSet trustedPublicKeys(Path file) {
        if (file == null || !file.isAbsolute()) {
            throw new IllegalArgumentException("Commerce identity requires an absolute public JWKS file path");
        }
        try (var stream = Files.newInputStream(file)) {
            byte[] content = stream.readNBytes(MAX_KEYS_BYTES + 1);
            if (content.length > MAX_KEYS_BYTES) {
                throw new IllegalArgumentException("Commerce public JWKS exceeds the supported size");
            }
            JWKSet keys = JWKSet.parse(new String(content, StandardCharsets.UTF_8));
            if (keys.getKeys().stream().anyMatch(JWK::isPrivate)) {
                throw new IllegalArgumentException("Commerce JWKS must contain public keys only");
            }
            return keys;
        } catch (IOException | ParseException failure) {
            throw new IllegalArgumentException("Commerce public JWKS is unavailable or invalid");
        }
    }
}
