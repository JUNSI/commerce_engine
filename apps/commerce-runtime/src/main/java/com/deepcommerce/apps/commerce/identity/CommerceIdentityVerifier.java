package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jwt.JWTClaimsSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.time.Clock;

/** Verifies a bearer identity for an endpoint's required kind and requested tenant. */
@Service
@Profile("commerce-api")
public final class CommerceIdentityVerifier {
    public enum Kind {
        CUSTOMER, GUEST, SERVICE
    }

    public static final class Caller {
        private final TenantId tenant;
        private final Kind kind;
        private final String issuer;
        private final String audience;
        private final String subject;
        private final String exportOperator;
        private final CheckoutDelegation checkoutDelegation;

        private Caller(TenantId tenant, Kind kind, String issuer, String audience, String subject, String exportOperator,
                CheckoutDelegation checkoutDelegation) {
            this.tenant = tenant;
            this.kind = kind;
            this.issuer = issuer;
            this.audience = audience;
            this.subject = subject;
            this.exportOperator = exportOperator;
            this.checkoutDelegation = checkoutDelegation;
        }

        public TenantId tenant() { return tenant; }
        public Kind kind() { return kind; }
        public String issuer() { return issuer; }
        public String audience() { return audience; }
        public String subject() { return subject; }
        public String exportOperator() { return exportOperator; }
        public CheckoutDelegation checkoutDelegation() { return checkoutDelegation; }
    }

    private final ObjectProvider<CommerceIdentitySource> source;
    private final Environment environment;

    public CommerceIdentityVerifier(ObjectProvider<CommerceIdentitySource> source, Environment environment) {
        this.source = source;
        this.environment = environment;
    }

    public Caller authenticate(String authorization, TenantId tenant, Kind requiredKind) {
        if (tenant == null) {
            throw new DcException(DcErrorCode.UNAUTHORIZED);
        }
        return verify(authorization, tenant, requiredKind, null);
    }

    /** Selects the tenant only from the single verified service binding. */
    public Caller authenticateService(String authorization) {
        return verify(authorization, null, Kind.SERVICE, null);
    }

    public Caller authenticateExportSubmit(String authorization, TransactionScope scope) {
        return verify(authorization, scope.tenantId(), Kind.SERVICE, scope);
    }

    private Caller verify(String authorization, TenantId requestedTenant, Kind requiredKind, TransactionScope exportScope) {
        if (authorization == null || authorization.length() > 16_384
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                || authorization.substring(7).isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED);
        }
        var verifier = source.getIfUnique();
        if (verifier == null) {
            throw unavailable();
        }
        var snapshot = verifier.activeSnapshot().orElseThrow(CommerceIdentityVerifier::unavailable);
        for (var binding : snapshot.bindings()) {
            if (binding.kind() != requiredKind || (requestedTenant != null && !binding.tenant().equals(requestedTenant))) {
                continue;
            }
            try {
                IdentityEndpoint.requireTrustedUri(binding.issuer(), environment);
            } catch (IllegalArgumentException e) {
                throw unavailable();
            }
            try {
                var claims = JwtUtils.verify(authorization, binding::keys, binding.issuer(),
                        binding.audience(), Clock.systemUTC());
                long scopes = snapshot.bindings().stream()
                        .filter(candidate -> candidate.issuer().equals(claims.getIssuer()))
                        .filter(candidate -> claims.getAudience().contains(candidate.audience()))
                        .count();
                if (scopes != 1) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED);
                }
                String tokenId = claims.getJWTID();
                if (tokenId == null || tokenId.isBlank()) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED);
                }
                var status = verifier.status(binding, authorization, claims.getSubject());
                if (status == CommerceIdentitySource.TokenStatus.ACTIVE) {
                    String operator = exportScope == null ? null : exportOperator(claims, exportScope);
                    var checkout = binding.kind() == Kind.SERVICE
                            ? CheckoutDelegation.decode(claims.getClaim("checkout_delegation")) : null;
                    return new Caller(binding.tenant(), binding.kind(), binding.issuer(), binding.audience(),
                            claims.getSubject(), operator, checkout);
                }
                if (status == CommerceIdentitySource.TokenStatus.REVOKED) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED);
                }
                throw unavailable();
            } catch (JwtUtils.InvalidToken e) {
                // Another approved authority may issue the same identity kind for this tenant.
            }
        }
        throw new DcException(DcErrorCode.UNAUTHORIZED);
    }

    private static String exportOperator(JWTClaimsSet claims, TransactionScope scope) {
        if (!(claims.getClaim("export_operator") instanceof String operator) || operator.isBlank()
                || !operator.equals(operator.strip()) || operator.length() > 256
                || operator.codePoints().anyMatch(Character::isISOControl)
                || AdminActiveScope.decode(claims.getClaim("export_scope")).filter(scope::equals).isEmpty()) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return operator;
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
