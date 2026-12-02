package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.order-search.replay", name = "enabled", havingValue = "true")
@Slf4j
class OrderSearchReplayConfiguration {
    public record Settings(List<Grant> grants) {
    }

    public record Grant(String issuer, String audience, String subject, String tenant, String maison, String market, String seller) {
        GrantKey key(Environment environment) {
            requirePrincipalPart(issuer, "issuer");
            IdentityEndpoint.requireTrustedUri(issuer, environment);
            requirePrincipalPart(audience, "audience");
            requirePrincipalPart(subject, "subject");
            return new GrantKey(issuer, audience, subject, new TransactionScope(
                    new TenantId(requiredScopePart(tenant)), new MaisonId(requiredScopePart(maison)),
                    new MarketId(requiredScopePart(market)), new SellingLegalEntityId(requiredScopePart(seller))));
        }
    }

    private record GrantKey(String issuer, String audience, String subject, TransactionScope scope) {
    }

    @Bean
    OrderSearchReplayAuthority configuredOrderSearchReplayAuthority(Environment environment) {
        Set<GrantKey> configured;
        try {
            var settings = Binder.get(environment).bind("ce.order-search.replay", Settings.class)
                    .orElseThrow(() -> new IllegalArgumentException("Explicit replay grants are required"));
            configured = loadGrants(settings, environment);
        } catch (BindException | IllegalArgumentException failure) {
            log.warn("Order search replay is unavailable due to invalid grant configuration");
            return (caller, scope) -> { throw new DcException(DcErrorCode.INTERNAL_ERROR, true); };
        }
        return (caller, scope) -> caller != null && caller.kind() == Kind.SERVICE
                && configured.contains(new GrantKey(caller.issuer(), caller.audience(), caller.subject(), scope));
    }

    private static Set<GrantKey> loadGrants(Settings settings, Environment environment) {
        if (settings.grants() == null || settings.grants().isEmpty()) {
            throw new IllegalArgumentException("Explicit replay grants are required");
        }
        var grants = new HashSet<GrantKey>();
        for (Grant rule : settings.grants()) {
            if (rule == null || !grants.add(rule.key(environment))) {
                throw new IllegalArgumentException("Order search replay grants must be complete and unique");
            }
        }
        return Set.copyOf(grants);
    }

    private static String requiredScopePart(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Order search replay requires a complete transaction scope");
        }
        return value;
    }

    private static void requirePrincipalPart(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.strip())
                || value.length() > 1024 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Order search replay requires an exact " + field);
        }
    }
}
