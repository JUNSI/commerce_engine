package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Explicit deployment grants for a single internal capability. */
@Slf4j
public final class ServiceScopeGrants {
    public record Settings(List<Grant> grants) {}

    public record Grant(String issuer, String audience, String subject, String tenant, String maison,
                        String market, String seller) {
        private Key key(Environment environment) {
            var endpoint = IdentityEndpoint.requireTrustedUri(principal(issuer), environment);
            return new Key(endpoint.toString(), principal(audience), principal(subject), new TransactionScope(
                    new TenantId(required(tenant)), new MaisonId(required(maison)), new MarketId(required(market)),
                    new SellingLegalEntityId(required(seller))));
        }
    }

    private record Key(String issuer, String audience, String subject, TransactionScope scope) {}

    private final Set<Key> granted;

    private ServiceScopeGrants(Set<Key> granted) {
        this.granted = granted;
    }

    public static ServiceScopeGrants load(Environment environment, String propertyPrefix) {
        try {
            var settings = Binder.get(environment).bind(propertyPrefix, Settings.class)
                    .orElseThrow(() -> new IllegalArgumentException("Explicit service grants are required"));
            if (settings.grants() == null || settings.grants().isEmpty()) {
                throw new IllegalArgumentException("Explicit service grants are required");
            }
            var keys = new HashSet<Key>();
            for (Grant grant : settings.grants()) {
                if (grant == null || !keys.add(grant.key(environment))) {
                    throw new IllegalArgumentException("Service grants must be complete and unique");
                }
            }
            return new ServiceScopeGrants(Set.copyOf(keys));
        } catch (BindException | IllegalArgumentException failure) {
            log.warn("Internal Commerce capability {} is unavailable due to invalid service grants", propertyPrefix);
            return new ServiceScopeGrants(Set.of());
        }
    }

    public boolean allows(Caller caller, TransactionScope scope) {
        if (granted.isEmpty()) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        return caller != null && caller.kind() == Kind.SERVICE && scope != null && scope.tenantId().equals(caller.tenant())
                && granted.contains(new Key(caller.issuer(), caller.audience(), caller.subject(), scope));
    }

    private static String required(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Complete service scope required");
        }
        return value;
    }

    private static String principal(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip())
                || value.length() > 1024 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Exact service principal required");
        }
        return value;
    }
}
