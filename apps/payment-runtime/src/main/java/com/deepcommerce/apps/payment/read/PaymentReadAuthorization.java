package com.deepcommerce.apps.payment.read;

import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.IdentityVerificationHttpClient;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.Set;

/** Authorizes service-only reads in the Payment application. */
@Component
@ConditionalOnProperty(prefix = PaymentReadAuthorization.PREFIX, name = "enabled", havingValue = "true")
class PaymentReadAuthorization {
    enum Surface { STANDALONE, ORDER }

    static final String PREFIX = "ce.payment.internal-read";
    private final Authority authority;
    private final ObjectMapper mapper;
    private final IdentityVerificationHttpClient online = new IdentityVerificationHttpClient();

    PaymentReadAuthorization(Environment environment, ObjectMapper mapper) {
        this.authority = load(environment);
        this.mapper = mapper;
    }

    void require(String authorization, TransactionScope scope, Surface surface) {
        if (authorization == null || authorization.length() > 16_384
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7) || authorization.substring(7).isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (authority == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        JWTClaimsSet claims;
        try {
            claims = JwtUtils.verify(authorization, authority::keys, authority.issuer(), authority.audience(), Clock.systemUTC());
        } catch (JwtUtils.InvalidToken rejected) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (claims.getAudience().size() != 1 || !validIdentifier(claims.getJWTID())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!scope.tenantId().value().equals(claims.getClaim("tenant_id"))
                || !authority.grants().contains(new ScopeGrant(claims.getSubject(), scope, surface))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        switch (online.status(authority.verifier(), authorization, claims.getSubject(), mapper)) {
            case ACTIVE -> { }
            case REVOKED -> throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            case UNAVAILABLE -> throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private static Authority load(Environment environment) {
        try {
            Binder binder = Binder.get(environment);
            var strict = new NoUnboundElementsBindHandler(BindHandler.DEFAULT);
            var settings = binder.bind(PREFIX + ".authority", Bindable.of(AuthoritySettings.class), strict)
                    .orElseThrow(() -> new IllegalArgumentException("Explicit Payment read authority is required"));
            var entries = binder.bind(PREFIX + ".grants", Bindable.listOf(GrantSettings.class), strict)
                    .orElseGet(java.util.List::of);
            var grants = new HashSet<ScopeGrant>();
            for (var entry : entries) {
                if (entry == null || !grants.add(entry.grant())) {
                    throw new IllegalArgumentException("Payment read grants must be complete and unique");
                }
            }
            if (grants.isEmpty()) {
                throw new IllegalArgumentException("Explicit Payment read grants are required");
            }
            URI issuer = IdentityEndpoint.requireTrustedUri(identifier(settings.issuer()), environment);
            URI verifier = IdentityEndpoint.requireTrustedUri(identifier(settings.verifierUrl()), environment);
            return new Authority(issuer.toString(), identifier(settings.audience()), verifier,
                    JwtUtils.readPublicKeys(settings.publicJwksFile()), Set.copyOf(grants));
        } catch (BindException | IllegalArgumentException invalid) {
            LoggerFactory.getLogger(PaymentReadAuthorization.class).warn("Internal Payment reads have no usable caller configuration");
            return null;
        }
    }

    record AuthoritySettings(String issuer, String audience, String verifierUrl, Path publicJwksFile) {}

    record GrantSettings(String subject, String tenant, String maison, String market, String seller, boolean orderOnly) {
        ScopeGrant grant() {
            return new ScopeGrant(identifier(subject), new TransactionScope(new TenantId(identifier(tenant)),
                    new MaisonId(identifier(maison)), new MarketId(identifier(market)), new SellingLegalEntityId(identifier(seller))),
                    orderOnly ? Surface.ORDER : Surface.STANDALONE);
        }
    }

    private record ScopeGrant(String subject, TransactionScope scope, Surface surface) {}
    private record Authority(String issuer, String audience, URI verifier, JWKSet keys, Set<ScopeGrant> grants) {}

    private static boolean validIdentifier(String value) {
        return value != null && !value.isBlank() && value.length() <= 2048 && value.equals(value.strip())
                && !"*".equals(value) && value.codePoints().noneMatch(Character::isISOControl);
    }

    static String identifier(String value) {
        if (!validIdentifier(value)) {
            throw new IllegalArgumentException("Exact Payment read identifier required");
        }
        return value;
    }
}
