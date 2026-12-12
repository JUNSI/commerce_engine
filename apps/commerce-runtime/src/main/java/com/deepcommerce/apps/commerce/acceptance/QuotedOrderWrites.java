package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.UUID;

/** Writes order prices and the one-time checkout association in the acceptance transaction. */
@Component
@Profile("commerce-api")
@Transactional(propagation = Propagation.MANDATORY)
class QuotedOrderWrites {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    QuotedOrderWrites(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    void write(long orderId, TransactionScope scope, UUID quoteId, QuoteSnapshot quote, CheckoutOrderInput input) {
        try {
            jdbc.update("UPDATE orders SET shipping_address=? WHERE id=?",
                    mapper.writeValueAsString(input.shippingAddress()), orderId);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not persist checkout address", failure);
        }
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
    record LegacyOrder(long id, String orderNo, String status, String channel, long customerId,
                       BigDecimal totalAmount, String currency, long version) {}

    @Transactional(readOnly = true)
    LegacyOrder legacyResponse(TransactionScope scope, long buyer, String channel, OrderAcceptanceCommand.AcceptedOrder accepted) {
        var rows = jdbc.query("""
                SELECT orders.order_no, quote.total_amount, quote.currency
                FROM order_checkout_quote link
                JOIN orders ON orders.id = link.order_id
                JOIN checkout_quote_snapshot quote ON quote.quote_id = link.quote_id
                WHERE link.order_id=? AND link.tenant_id=? AND link.maison_id=? AND link.market_id=?
                    AND link.selling_legal_entity_id=? AND orders.customer_id=?
                """, (row, n) -> new LegacyOrder(accepted.orderId(), row.getString("order_no"), "DRAFT", channel,
                        buyer, row.getBigDecimal("total_amount"), row.getString("currency"), accepted.version()),
                accepted.orderId(), scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), buyer);
        if (rows.isEmpty()) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        return rows.get(0);
    }

}
