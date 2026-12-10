package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.UUID;

/** Writes order prices and the one-time checkout association in the acceptance transaction. */
@Component
@Profile("commerce-api")
@Transactional(propagation = Propagation.MANDATORY)
class QuotedOrderWrites {
    private final JdbcTemplate jdbc;

    QuotedOrderWrites(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void write(long orderId, TransactionScope scope, UUID quoteId, QuoteSnapshot quote) {
        if (jdbc.update("""
                UPDATE carts SET cart_status='CheckedOut', version=version+1, updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND version=? AND cart_status='InPreparation'
                """, quote.cartId(), quote.cartVersion()) != 1) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        jdbc.update("""
                INSERT INTO order_checkout_quote
                    (order_id, cart_id, quote_id, tenant_id, maison_id, market_id, selling_legal_entity_id)
                VALUES (?,?,?,?,?,?,?)
                """, orderId, quote.cartId(), quoteId.toString(), scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());

        // The legacy JPA mapping omits the required, order-local line sequence.
        var lines = new ArrayList<Object[]>(quote.lines().size());
        int lineNumber = 1;
        for (var line : quote.lines()) {
            lines.add(new Object[]{orderId, lineNumber++, line.sku(), line.quantity(), line.unitPrice(),
                    line.total(), quote.currency()});
        }
        jdbc.batchUpdate("""
                INSERT INTO order_items (order_id, line_id, sku_id, qty, price_snapshot, line_total, currency,
                    created_at, updated_at)
                VALUES (?,?,?,?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, lines);
    }
}
