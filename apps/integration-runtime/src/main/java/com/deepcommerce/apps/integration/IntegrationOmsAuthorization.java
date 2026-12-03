package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.IdentityVerificationHttpClient;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Uses signed service claims for tenant selection and explicit operation grants for dispatch. */
@Component
@ConditionalOnProperty(prefix = "ce.oms.internal", name = "enabled", havingValue = "true")
class IntegrationOmsAuthorization {
    enum Operation { HANDOFF, QUERY }
    record Settings(List<AuthorityProperties> authorities) {}
    record AuthorityProperties(String issuer, String audience, String verifierUrl, Path publicJwksFile, List<GrantProperties> grants) {}
    record GrantProperties(String subject, String tenant, String connector, boolean handoff, boolean query) {}

    private record IssuerAudience(String issuer, String audience) {}
    private record Grant(String subject, OperationScope scope) {}
    private record Authority(URI verifier, JWKSet keys, Map<Grant, GrantProperties> grants) {}
    private final Map<IssuerAudience, Authority> authorities;
    private final ObjectMapper mapper;
    private final IdentityVerificationHttpClient online = new IdentityVerificationHttpClient();

    IntegrationOmsAuthorization(Environment environment, ObjectMapper mapper) {
        this.authorities = load(environment);
        this.mapper = mapper;
    }

    OperationScope authorize(String authorization, String connector, Operation operation) {
        if (authorization == null || authorization.length() > 16_384
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7) || authorization.substring(7).isBlank()) {
            throw failure(HttpStatus.UNAUTHORIZED);
        }
        if (authorities.isEmpty()) {
            throw failure(HttpStatus.SERVICE_UNAVAILABLE);
        }
        for (var binding : authorities.entrySet()) {
            var key = binding.getKey();
            var authority = binding.getValue();
            JWTClaimsSet claims;
            try {
                claims = JwtUtils.verify(authorization, authority::keys, key.issuer(), key.audience(), Clock.systemUTC());
            } catch (JwtUtils.InvalidToken rejected) {
                continue;
            }
            if (claims.getAudience().size() != 1 || !validIdentifier(claims.getJWTID())) {
                throw failure(HttpStatus.UNAUTHORIZED);
            }
            if (!(claims.getClaim("tenant_id") instanceof String tenant) || !validIdentifier(tenant)) {
                throw failure(HttpStatus.FORBIDDEN);
            }
            var scope = new OperationScope(tenant, connector);
            var grant = authority.grants().get(new Grant(claims.getSubject(), scope));
            if (grant == null || (operation == Operation.HANDOFF && !grant.handoff())
                    || (operation == Operation.QUERY && !grant.query())) {
                throw failure(HttpStatus.FORBIDDEN);
            }
            return switch (online.status(authority.verifier(), authorization, claims.getSubject(), mapper)) {
                case ACTIVE -> scope;
                case REVOKED -> throw failure(HttpStatus.UNAUTHORIZED);
                case UNAVAILABLE -> throw failure(HttpStatus.SERVICE_UNAVAILABLE);
            };
        }
        throw failure(HttpStatus.UNAUTHORIZED);
    }

    private static Map<IssuerAudience, Authority> load(Environment environment) {
        try {
            var settings = Binder.get(environment).bind("ce.oms.internal", Settings.class).orElse(null);
            if (settings == null || settings.authorities() == null || settings.authorities().isEmpty()) {
                throw new IllegalArgumentException("Explicit OMS caller authorities are required");
            }
            var bindings = new HashMap<IssuerAudience, Authority>();
            for (var value : settings.authorities()) {
                if (value == null) {
                    throw new IllegalArgumentException("OMS caller authorities must be complete");
                }
                URI issuer = IdentityEndpoint.requireTrustedUri(required(value.issuer()), environment);
                URI verifier = IdentityEndpoint.requireTrustedUri(required(value.verifierUrl()), environment);
                var key = new IssuerAudience(issuer.toString(), required(value.audience()));
                var authority = new Authority(verifier, JwtUtils.readPublicKeys(value.publicJwksFile()), grants(value.grants()));
                if (bindings.putIfAbsent(key, authority) != null) {
                    throw new IllegalArgumentException("OMS caller authorities must be unique");
                }
            }
            return Map.copyOf(bindings);
        } catch (BindException | IllegalArgumentException invalid) {
            LoggerFactory.getLogger(IntegrationOmsAuthorization.class).warn("Internal OMS transport has no usable caller configuration");
            return Map.of();
        }
    }

    private static Map<Grant, GrantProperties> grants(List<GrantProperties> entries) {
        if (entries == null || entries.isEmpty()) {
            throw new IllegalArgumentException("Explicit OMS caller grants are required");
        }
        var grants = new HashMap<Grant, GrantProperties>();
        for (var value : entries) {
            if (value == null) {
                throw new IllegalArgumentException("OMS caller grants must be complete");
            }
            var scope = new OperationScope(required(value.tenant()), required(value.connector()));
            if ((!value.handoff() && !value.query()) || grants.putIfAbsent(new Grant(required(value.subject()), scope), value) != null) {
                throw new IllegalArgumentException("OMS caller grants must be unique and grant an operation");
            }
        }
        return Map.copyOf(grants);
    }

    static boolean validIdentifier(String input) {
        return input != null && !input.isBlank() && input.length() <= 512 && input.equals(input.strip())
                && input.codePoints().noneMatch(Character::isISOControl);
    }

    private static String required(String input) {
        if (!validIdentifier(input)) {
            throw new IllegalArgumentException("OMS caller identifiers must be complete");
        }
        return input;
    }

    private static ResponseStatusException failure(HttpStatus status) {
        return new ResponseStatusException(status);
    }
}
