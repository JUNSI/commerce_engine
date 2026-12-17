package com.deepcommerce.order.application.service;

import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Standalone publishers address aggregates by the original number, not a Commerce checkout ID. */
@Component
public class StandaloneOrderFacts implements OutboxCreationFactsProvider {
    private final JdbcTemplate jdbc;

    private final String source;

    public StandaloneOrderFacts(JdbcTemplate jdbc,
            @org.springframework.beans.factory.annotation.Value("${spring.application.name}") String source) {
        this.source = source;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxCreationFacts forAggregate(String type, String number) {
        if (!"order".equals(type) || number == null || number.isBlank()) {
            throw new IllegalArgumentException("Expected an original order number");
        }
        return jdbc.queryForObject("""
                SELECT o.order_no, o.version, o.channel, o.store_code, a.order_no AS assigned_number,
                       a.tenant_id, a.maison_id, a.market_id, a.selling_entity_id,
                       a.creation_release_id, a.creation_trace_id
                FROM orders o JOIN order_ownership a ON a.order_id = o.id
                WHERE o.order_no = ? AND o.is_deleted = FALSE AND OCTET_LENGTH(a.principal_key) = 32
                FOR UPDATE
                """, (row, index) -> {
            String release = row.getString("creation_release_id");
            String trace = row.getString("creation_trace_id");
            Long version = row.getObject("version", Long.class);
            if (!number.equals(row.getString("order_no")) || !number.equals(row.getString("assigned_number"))
                    || !ScopeIdentifier.isTenant(row.getString("tenant_id"))
                    || !ScopeIdentifier.isExact(row.getString("maison_id"))
                    || !ScopeIdentifier.isExact(row.getString("market_id"))
                    || !ScopeIdentifier.isExact(row.getString("selling_entity_id"))
                    || release == null || release.isBlank() || trace == null || trace.isBlank()
                    || version == null || version < 0) {
                throw new IllegalStateException("Missing or inconsistent standalone order origin");
            }
            return new OutboxCreationFacts(row.getString("tenant_id"), source, version,
                    trace, release, null, row.getString("channel"), row.getString("store_code"), number);
        }, number);
    }
}
