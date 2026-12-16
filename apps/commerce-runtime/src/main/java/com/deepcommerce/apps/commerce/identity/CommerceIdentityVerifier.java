package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import com.deepcommerce.platform.ownership.TransactionScope;

/** Verifies a bearer identity for an endpoint's required kind and requested tenant. */
@Service
@Profile("commerce-api")
public final class CommerceIdentityVerifier {
    public enum Kind {
        CUSTOMER, GUEST, SERVICE
    }

    public enum ReadOperation { ORDER_READ, CART_READ }

    public enum WriteOperation { ORDER_WRITE, CART_WRITE, ORDER_SEARCH_REPLAY }

    /** One verified operation on one selling tuple. Existing records still require owner checks. */
    public static final class WriteAccess {
        private final Caller caller;
        private final CommerceIdentitySource.WriteGrant grant;

        private WriteAccess(Caller caller, CommerceIdentitySource.WriteGrant grant) {
            this.caller = caller;
            this.grant = grant;
        }

        public Caller caller() { return caller; }
        public WriteOperation operation() { return grant.operation(); }
        public TransactionScope scope() { return grant.scope(); }
        public OptionalLong customerId() {
            return grant.customerId() == null ? OptionalLong.empty() : OptionalLong.of(grant.customerId());
        }

        public void require(WriteOperation expected, TransactionScope target) {
            if (expected != operation() || !scope().equals(target)) throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }

    /** Request-local proof. Apply the tuple set AND the owner predicate before counting or paging. */
    public static final class ReadAccess {
        private final Caller caller;
        private final ReadOperation operation;
        private final Set<TransactionScope> scopes;

        private ReadAccess(Caller caller, ReadOperation operation, Set<TransactionScope> scopes) {
            this.caller = caller;
            this.operation = operation;
            this.scopes = Set.copyOf(scopes);
        }

        public Caller caller() { return caller; }
        public ReadOperation operation() { return operation; }
        public Set<TransactionScope> scopes() { return scopes; }
        public boolean requiresOwner() { return caller.kind() != Kind.SERVICE; }

        public boolean allows(ReadOperation requested, TransactionScope scope, Kind ownerKind,
                              String ownerIssuer, String ownerSubject) {
            return operation == requested && scope != null && scopes.contains(scope)
                    && (!requiresOwner() || (caller.kind() == ownerKind && caller.issuer().equals(ownerIssuer)
                    && caller.subject().equals(ownerSubject)));
        }
    }

    public static final class Caller {
        private final TenantId tenant;
        private final Kind kind;
        private final String issuer;
        private final String subject;

        private Caller(TenantId tenant, Kind kind, String issuer, String subject) {
            this.tenant = tenant;
            this.kind = kind;
            this.issuer = issuer;
            this.subject = subject;
        }

        public String tenant() { return tenant.value(); }
        public TenantId tenantId() { return tenant; }
        public Kind kind() { return kind; }
        public String issuer() { return issuer; }
        public String subject() { return subject; }
    }

    private final ObjectProvider<CommerceIdentitySource> source;
    private final Environment environment;

    public CommerceIdentityVerifier(ObjectProvider<CommerceIdentitySource> source, Environment environment) {
        this.source = source;
        this.environment = environment;
    }

    public Caller authenticate(String authorization, TenantId tenant, Kind requiredKind) {
        return verify(authorization, tenant, requiredKind).caller();
    }

    /** No tenant or operation is supplied by the legacy checkout stub. Never authorize that path. */
    @Deprecated
    public Caller authenticateService(String authorization) {
        throw new DcException(DcErrorCode.FORBIDDEN);
    }

    public ReadAccess authorize(String authorization, TenantId tenant, Kind requiredKind, ReadOperation operation) {
        var verified = verify(authorization, tenant, requiredKind);
        var caller = verified.caller();
        var scopes = verified.binding().reads().stream()
                .filter(grant -> grant.subject().equals(caller.subject()) && grant.operation() == operation)
                .map(CommerceIdentitySource.ReadGrant::scope).collect(Collectors.toUnmodifiableSet());
        if (scopes.isEmpty()) throw new DcException(DcErrorCode.FORBIDDEN);
        return new ReadAccess(caller, operation, scopes);
    }

    public WriteAccess authorizeWrite(String authorization, TenantId tenant, Kind requiredKind,
                                      WriteOperation operation, TransactionScope target) {
        var verified = verify(authorization, tenant, requiredKind);
        var caller = verified.caller();
        var grant = verified.binding().writes().stream()
                .filter(candidate -> candidate.operation() == operation && candidate.subject().equals(caller.subject())
                        && candidate.scope().equals(target))
                .findFirst().orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN));
        return new WriteAccess(caller, grant);
    }

    private record Verified(Caller caller, CommerceIdentitySource.Binding binding) {}

    private Verified verify(String authorization, TenantId tenant, Kind requiredKind) {
        if (tenant == null || requiredKind == null || authorization == null || authorization.length() > 16_384
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                || authorization.indexOf(',') >= 0 || authorization.substring(7).isBlank()
                || authorization.substring(7).codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw new DcException(DcErrorCode.UNAUTHORIZED);
        }
        var verifier = source.getIfUnique();
        if (verifier == null) {
            throw unavailable();
        }
        var snapshot = verifier.activeSnapshot().orElseThrow(CommerceIdentityVerifier::unavailable);
        for (var binding : snapshot.bindings()) {
            if (!binding.tenant().equals(tenant) || binding.kind() != requiredKind) {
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
                if (claims.getAudience().size() != 1 || !CommerceIdentitySource.exact(claims.getSubject())) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED);
                }
                String tokenId = claims.getJWTID();
                if (tokenId == null || tokenId.isBlank()) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED);
                }
                var status = verifier.status(binding, authorization, claims.getSubject());
                if (status == CommerceIdentitySource.TokenStatus.ACTIVE) {
                    if (!claims.getExpirationTime().toInstant().isAfter(Clock.systemUTC().instant())) {
                        throw new DcException(DcErrorCode.UNAUTHORIZED);
                    }
                    return new Verified(new Caller(binding.tenant(), binding.kind(), binding.issuer(), claims.getSubject()), binding);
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

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
