package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.projection.OrderSearchAccess;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation.ORDER_READ;

/** One exact sales tuple per lookup. No order identifiers come from a search hit or an untrusted caller. */
@Service
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.read.enabled", havingValue = "true")
final class VerifiedOrderSearchAccess implements OrderSearchAccess {
    private final CommerceIdentityVerifier verifier;
    private final JdbcTemplate jdbc;

    VerifiedOrderSearchAccess(CommerceIdentityVerifier verifier, JdbcTemplate jdbc) {
        this.verifier = verifier;
        this.jdbc = jdbc;
    }

    @Override
    public Selection authorize(String bearer, Kind kind, TransactionScope scope, String number) {
        if (scope == null || kind == null || number == null || number.isBlank() || number.length() > 64
                || !number.equals(number.strip()) || number.codePoints().anyMatch(Character::isISOControl)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        var access = verifier.authorize(bearer, scope.tenantId(), kind, ORDER_READ);
        if (!access.scopes().contains(scope)) throw new DcException(DcErrorCode.FORBIDDEN);
        var caller = access.caller();
        byte[] owner = access.requiresOwner() ? PrincipalKey.digest(caller.kind(), caller.issuer(), caller.subject()) : null;
        return () -> lookup(scope, number, owner);
    }

    private Revision lookup(TransactionScope scope, String number, byte[] owner) {
        var args = new ArrayList<Object>(List.of(scope.getTenantId(), number,
                scope.getMaisonId(), scope.getMarketId(), scope.getSellingEntityId(), scope.getTenantId(),
                scope.getMaisonId(), scope.getMarketId(), scope.getSellingEntityId(), number, number));
        if (owner != null) args.add(owner);
        var matches = jdbc.query("""
                SELECT o.id, o.version, o.status, o.channel, o.order_no, a.order_no AS assigned,
                       a.tenant_id, a.maison_id, a.market_id, a.selling_entity_id
                  FROM order_ownership a JOIN orders o ON o.id=a.order_id
                 WHERE a.tenant_id=? AND a.order_no=? AND o.is_deleted=false
                   AND a.maison_id=? AND a.market_id=? AND a.selling_entity_id=?
                   AND CAST(a.tenant_id AS BINARY)=CAST(? AS BINARY)
                   AND CAST(a.maison_id AS BINARY)=CAST(? AS BINARY)
                   AND CAST(a.market_id AS BINARY)=CAST(? AS BINARY)
                   AND CAST(a.selling_entity_id AS BINARY)=CAST(? AS BINARY)
                   AND CAST(a.order_no AS BINARY)=CAST(? AS BINARY)
                   AND CAST(o.order_no AS BINARY)=CAST(? AS BINARY)
                """ + (owner == null ? "" : " AND a.principal_key=?") + " LIMIT 2", (rs, i) -> {
            var version = rs.getObject("version", Long.class);
            if (version == null || version < 0 || !number.equals(rs.getString("assigned"))
                    || !number.equals(rs.getString("order_no")) || !scope.getTenantId().equals(rs.getString("tenant_id"))
                    || !scope.getMaisonId().equals(rs.getString("maison_id"))
                    || !scope.getMarketId().equals(rs.getString("market_id"))
                    || !scope.getSellingEntityId().equals(rs.getString("selling_entity_id"))) throw hidden();
            return new Revision(rs.getLong("id"), version, rs.getString("status"), rs.getString("channel"));
        }, args.toArray());
        if (matches.size() != 1) throw hidden();
        return matches.get(0);
    }

    private static DcException hidden() {
        return new DcException(DcErrorCode.NOT_FOUND);
    }
}
