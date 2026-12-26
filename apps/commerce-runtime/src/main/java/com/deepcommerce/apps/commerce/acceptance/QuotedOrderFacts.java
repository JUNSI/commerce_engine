package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.order.infrastructure.event.OrderProjectionCapture;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Resolve the current revision against the original release, never a subsequently activated policy. */
@Component
@Profile("commerce-api")
@Import(OrderProjectionCapture.class)
class QuotedOrderFacts implements OutboxCreationFactsProvider {
    private final JdbcTemplate jdbc;

    QuotedOrderFacts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxCreationFacts forAggregate(String type, String id) {
        if (!"order".equals(type) || id == null || !id.matches("[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("Expected a persisted order ID");
        }
        return jdbc.queryForObject("""
                SELECT o.order_no,o.version,o.channel,o.store_code,l.tenant_id,l.trace_id,l.release_id
                FROM orders o JOIN order_ownership a ON a.order_id=o.id
                JOIN order_checkout_quote l ON l.order_id=o.id
                JOIN checkout_quote_snapshot q ON q.quote_id=l.quote_id AND q.cart_id=l.cart_id
                WHERE o.id=? AND o.is_deleted=0 AND BINARY o.order_no=BINARY a.order_no
                  AND o.customer_id=q.customer_id AND a.principal_key=q.principal_key
                  AND BINARY o.channel=BINARY l.channel
                  AND BINARY a.tenant_id=BINARY l.tenant_id AND l.tenant_id=q.tenant_id
                  AND BINARY a.maison_id=BINARY l.maison_id AND l.maison_id=q.maison_id
                  AND BINARY a.market_id=BINARY l.market_id AND l.market_id=q.market_id
                  AND BINARY a.selling_entity_id=BINARY l.selling_entity_id AND l.selling_entity_id=q.selling_entity_id
                FOR UPDATE
                """, (row, n) -> new OutboxCreationFacts(row.getString("tenant_id"), "commerce",
                row.getLong("version"), row.getString("trace_id"), row.getString("release_id"), null,
                row.getString("channel"), row.getString("store_code"), row.getString("order_no")), Long.parseLong(id));
    }
}
