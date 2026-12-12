package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.order.infrastructure.checkout.CheckoutOrderReference;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/** Reads registered buyer orders through their immutable checkout association and selling scope. */
@Service
@Profile("commerce-api")
public class CommerceCheckoutOrderReads {
    private final NamedParameterJdbcTemplate jdbc;
    private final CommerceOwnershipOperations ownership;

    CommerceCheckoutOrderReads(NamedParameterJdbcTemplate jdbc, CommerceOwnershipOperations ownership) {
        this.jdbc = jdbc;
        this.ownership = ownership;
    }

    @Transactional(readOnly = true)
    public OrderDetail find(Caller caller, CheckoutOrderReference reference) {
        var delegation = caller.checkoutDelegation();
        if (delegation == null) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var scope = delegation.scope();
        ownership.requireAssignment(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        var parameters = new MapSqlParameterSource("tenant", scope.tenantId().value())
                .addValue("maison", scope.maisonId().value()).addValue("market", scope.marketId().value())
                .addValue("seller", scope.sellingLegalEntityId().value()).addValue("cart", delegation.cartId())
                .addValue("buyer", delegation.buyerId()).addValue("channel", delegation.channel());
        var lookup = switch (reference.kind()) {
            case ID -> {
                parameters.addValue("id", reference.id());
                yield " AND o.id=:id";
            }
            case NUMBER -> {
                parameters.addValue("number", reference.value());
                yield " AND o.order_no=:number AND CAST(o.order_no AS BINARY)=CAST(:number AS BINARY)";
            }
        };
        var orders = jdbc.query("""
                SELECT o.id, o.order_no, o.status, o.channel, o.customer_id, o.total_amount,
                    o.currency, o.version, o.created_at, o.draft_order
                FROM order_checkout_quote link
                JOIN orders o ON o.id=link.order_id
                JOIN cart_ownership cart ON cart.cart_id=link.cart_id
                WHERE link.tenant_id=:tenant AND link.maison_id=:maison AND link.market_id=:market
                    AND link.selling_legal_entity_id=:seller AND cart.cart_no=:cart
                    AND CAST(cart.cart_no AS BINARY)=CAST(:cart AS BINARY)
                    AND o.customer_id=:buyer AND CAST(o.channel AS BINARY)=CAST(:channel AS BINARY)
                    AND COALESCE(o.is_deleted, 0)=0
                """ + lookup, parameters, (row, index) -> {
            var createdAt = row.getTimestamp("created_at");
            return new Header(row.getLong("id"), row.getString("order_no"), row.getString("status"),
                    row.getString("channel"), row.getLong("customer_id"), row.getBigDecimal("total_amount"),
                    row.getString("currency"), row.getLong("version"), createdAt == null ? null : createdAt.toInstant().toString(),
                    row.getBoolean("draft_order"));
        });
        if (orders.isEmpty()) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND);
        }
        var order = orders.get(0);
        var items = jdbc.query("""
                SELECT line_id, sku_id, sku_name_snapshot, qty, price_snapshot, line_total, currency
                FROM order_items WHERE order_id=:matchedOrder ORDER BY line_id, id
                """, parameters.addValue("matchedOrder", order.id()), (row, index) -> new Line(
                row.getInt("line_id"), row.getString("sku_id"), row.getString("sku_name_snapshot"), row.getInt("qty"),
                row.getBigDecimal("price_snapshot"), row.getBigDecimal("line_total"), row.getString("currency")));
        return new OrderDetail(order.id(), order.orderNo(), order.status(), order.channel(), order.customerId(),
                order.totalAmount(), order.currency(), order.version(), order.createdAt(), order.draftOrder(), items);
    }

    private record Header(long id, String orderNo, String status, String channel, long customerId,
                          BigDecimal totalAmount, String currency, long version, String createdAt, boolean draftOrder) {}

    public record Line(int lineId, String skuId, String skuNameSnapshot, int qty,
                       BigDecimal priceSnapshot, BigDecimal lineTotal, String currency) {}

    public record OrderDetail(long id, String orderNo, String status, String channel, long customerId,
                              BigDecimal totalAmount, String currency, long version, String createdAt,
                              boolean draftOrder, List<Line> items) {}
}
