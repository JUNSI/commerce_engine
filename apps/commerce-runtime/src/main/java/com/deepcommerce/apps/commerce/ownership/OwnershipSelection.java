package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** One predicate for the content, count and detail queries. Only server-side grants belong here. */
final class OwnershipSelection {
    private static final ObjectMapper JSON = new ObjectMapper();
    // Keep the indexed tenant comparison. A tuple must match one complete row
    // of the grant set, even under a case- or accent-insensitive table collation.
    static final String WHERE = """
             WHERE o.tenant_id = :tenant
               AND CAST(o.tenant_id AS BINARY) = CAST(:tenant AS BINARY)
               AND EXISTS (
                   SELECT 1 FROM JSON_TABLE(:tuples, '$[*]' COLUMNS (
                       maison VARCHAR(64) CHARACTER SET utf8mb4 PATH '$[0]' ERROR ON EMPTY ERROR ON ERROR,
                       market VARCHAR(64) CHARACTER SET utf8mb4 PATH '$[1]' ERROR ON EMPTY ERROR ON ERROR,
                       seller VARCHAR(64) CHARACTER SET utf8mb4 PATH '$[2]' ERROR ON EMPTY ERROR ON ERROR
                   )) AS g
                   WHERE CAST(o.maison_id AS BINARY) = CAST(g.maison AS BINARY)
                     AND CAST(o.market_id AS BINARY) = CAST(g.market AS BINARY)
                     AND CAST(o.selling_entity_id AS BINARY) = CAST(g.seller AS BINARY)
               )
            """;

    private final String tenant;
    private final String tuples;

    private final byte[] principalKey;

    OwnershipSelection(String authenticatedTenant, Kind kind, String issuer, String subject,
                       Set<TransactionScope> grants) {
        if (!valid(authenticatedTenant)) throw denied();
        principalKey = kind == Kind.SERVICE ? null : PrincipalKey.digest(kind, issuer, subject);
        if (grants == null || grants.isEmpty()) throw denied();
        var rows = new ArrayList<List<String>>();
        for (var scope : grants) {
            if (scope == null || !valid(scope.getTenantId()) || !valid(scope.getMaisonId())
                    || !valid(scope.getMarketId()) || !valid(scope.getSellingEntityId())) throw denied();
            if (!authenticatedTenant.equals(scope.getTenantId())) throw denied();
            rows.add(List.of(scope.getMaisonId(), scope.getMarketId(), scope.getSellingEntityId()));
        }
        tenant = authenticatedTenant;
        try {
            tuples = JSON.writeValueAsString(rows);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot encode ownership grants", e);
        }
    }

    private static boolean valid(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && !value.equals("*")
                && value.codePointCount(0, value.length()) <= 64 && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static DcException denied() {
        return new DcException(DcErrorCode.FORBIDDEN);
    }

    private Query bind(Query query) {
        if (principalKey != null) query.setParameter("principal", principalKey);
        return query.setParameter("tenant", tenant).setParameter("tuples", tuples);
    }

    <T> Optional<T> detail(EntityManager em, Class<T> type, Object id) {
        var lookup = from(type) + (type == OrderOwnership.class
                ? " AND o.order_no = :id AND CAST(o.order_no AS BINARY) = CAST(:id AS BINARY)"
                : " AND o.cart_id = :id");
        List<?> rows = bind(em.createNativeQuery("SELECT o.*" + lookup, type))
                .setParameter("id", id).setMaxResults(2).getResultList();
        if (rows.size() > 1) throw denied();
        return rows.isEmpty() ? Optional.empty() : Optional.of(type.cast(rows.get(0)));
    }

    <T> Page<T> page(EntityManager em, Class<T> type, Pageable page) {
        if (page == null || page.isUnpaged() || page.getSort().isSorted()) {
            throw new IllegalArgumentException("Expected a bounded page in ownership ID order");
        }
        var from = from(type);
        long total = ((Number) bind(em.createNativeQuery("SELECT COUNT(*)" + from)).getSingleResult()).longValue();
        List<?> rows = bind(em.createNativeQuery("SELECT o.*" + from + " ORDER BY o.id", type))
                .setFirstResult(Math.toIntExact(page.getOffset())).setMaxResults(page.getPageSize()).getResultList();
        return new PageImpl<>(rows.stream().map(type::cast).toList(), page, total);
    }

    private String from(Class<?> type) {
        return table(type) + WHERE + (principalKey == null ? "" : " AND o.principal_key = :principal");
    }

    private static String table(Class<?> type) {
        if (type == OrderOwnership.class) return " FROM order_ownership o";
        if (type == CartOwnership.class) return " FROM cart_ownership o";
        throw new IllegalArgumentException("Unsupported ownership type");
    }
}
