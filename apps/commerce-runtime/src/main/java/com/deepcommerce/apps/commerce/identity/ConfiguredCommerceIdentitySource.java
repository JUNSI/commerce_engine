package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityConfiguration.Authority;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.IdentityVerificationHttpClient;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Uses deployed public key material and the existing online auth-forwarder verification response. */
final class ConfiguredCommerceIdentitySource implements CommerceIdentitySource {
    private final Snapshot snapshot;
    private final Map<Binding, URI> verifiers;
    private final ObjectMapper mapper;
    private final IdentityVerificationHttpClient client = new IdentityVerificationHttpClient();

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
                    authority.audience(), JwtUtils.readPublicKeys(authority.publicJwksFile()), authority.grants(),
                    authority.writeGrants());
            bindings.add(binding);
            endpoints.put(binding, verifier);
        }
        snapshot = new Snapshot(bindings);
        verifiers = Map.copyOf(endpoints);
        this.mapper = mapper;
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
        return switch (client.status(endpoint, authorization, verifiedSubject, mapper)) {
            case ACTIVE -> TokenStatus.ACTIVE;
            case REVOKED -> TokenStatus.REVOKED;
            case UNAVAILABLE -> TokenStatus.UNAVAILABLE;
        };
    }
}
