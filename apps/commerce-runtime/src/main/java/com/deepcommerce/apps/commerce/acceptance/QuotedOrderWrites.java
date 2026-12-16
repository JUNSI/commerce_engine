package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteAccess;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.infrastructure.event.OrderProjectionCapture;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.idempotency.CommandReceipts;
import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Internal registered-customer draft. A draft is neither risk confirmation nor payment authorization. */
@Service
@Profile("commerce-api")
class QuotedOrderWrites {
    interface OriginSource {
        Origin pin(WriteAccess access, long cartId, UUID quoteId);
    }

    record Origin(TransactionScope scope, String releaseId, String traceId) {
        Origin {
            if (scope == null || invalid(releaseId, 128) || invalid(traceId, 64)) throw unavailable();
        }

        private static boolean invalid(String value, int limit) {
            return value == null || value.isBlank() || value.length() > limit || !value.equals(value.strip())
                    || value.contains("*") || value.codePoints().anyMatch(Character::isISOControl);
        }
    }

    private final CommandReceipts receipts;
    private final CheckoutQuoteStore quotes;
    private final CommerceOwnershipOperations ownership;
    private final ObjectProvider<OriginSource> origins;
    private final ObjectProvider<OrderProjectionCapture> projections;
    private final EntityManager entities;
    private final JdbcTemplate jdbc;

    QuotedOrderWrites(JdbcTemplate jdbc, PlatformTransactionManager manager, CheckoutQuoteStore quotes,
                      CommerceOwnershipOperations ownership, ObjectProvider<OriginSource> origins,
                      ObjectProvider<OrderProjectionCapture> projections, EntityManager entities) {
        this.receipts = new CommandReceipts(jdbc, manager);
        this.quotes = quotes;
        this.ownership = ownership;
        this.origins = origins;
        this.projections = projections;
        this.entities = entities;
        this.jdbc = jdbc;
    }

    @Transactional(rollbackFor = Exception.class)
    public CommandReceipts.Result accept(WriteAccess access, long cartId, UUID quoteId, String key) {
        byte[] principal = ownership.requireCheckoutCustomer(access, WriteOperation.ORDER_WRITE);
        if (cartId <= 0 || quoteId == null) throw new DcException(DcErrorCode.INVALID_REQUEST);
        var caller = access.caller();
        long customer = access.customerId().orElseThrow();
        byte[] digest = CommandReceipts.digest("quoted-draft-v1", Long.toString(customer),
                Long.toString(cartId), quoteId.toString());
        var result = receipts.execute(access.scope(), caller.issuer(), caller.kind().name(), caller.subject(),
                "quoted-draft", key, digest, () -> persist(access, cartId, quoteId, customer));
        if (result.replayed()) {
            // Recheck persisted ownership even on replay. Do not require a still-open basket or unexpired quote.
            var scope = access.scope();
            var ids = jdbc.queryForList("""
                    SELECT o.id FROM orders o JOIN order_ownership a ON a.order_id=o.id
                    JOIN order_checkout_quote l ON l.order_id=o.id
                    WHERE BINARY o.order_no=BINARY ? AND BINARY a.order_no=BINARY o.order_no
                      AND o.customer_id=? AND a.principal_key=? AND o.is_deleted=0
                      AND BINARY a.tenant_id=BINARY ? AND BINARY a.maison_id=BINARY ?
                      AND BINARY a.market_id=BINARY ? AND BINARY a.selling_entity_id=BINARY ?
                      AND l.cart_id=? AND l.quote_id=? FOR UPDATE
                    """, Long.class, result.reference(), customer, principal, scope.getTenantId(),
                    scope.getMaisonId(), scope.getMarketId(), scope.getSellingEntityId(), cartId, quoteId.toString());
            if (ids.size() != 1) throw new DcException(DcErrorCode.NOT_FOUND);
        }
        return result;
    }

    private String persist(WriteAccess access, long cartId, UUID quoteId, long customer) {
        var source = origins.getIfUnique();
        var capture = projections.getIfUnique();
        if (source == null || capture == null) throw unavailable();
        var quote = quotes.resolve(access, cartId, quoteId);
        var origin = source.pin(access, cartId, quoteId);
        var scope = access.scope();
        if (origin == null || !scope.equals(origin.scope())) throw unavailable();
        String channel = jdbc.queryForObject("SELECT channel FROM carts WHERE id=? FOR UPDATE", String.class, cartId);
        if (channel == null || channel.isBlank()) throw new DcException(DcErrorCode.INVALID_REQUEST);

        var order = new Order();
        order.setOrderNo(UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(java.util.Locale.ROOT));
        order.setStatus("DRAFT");
        order.setDraftOrder(true);
        order.setGuest(false);
        order.setCustomerId(customer);
        order.setChannel(channel);
        order.setCurrency(quote.currency());
        order.setTotalAmount(quote.total());
        entities.persist(order);
        entities.flush();
        ownership.saveNewOrder(order.getId(), order.getOrderNo(), access, scope);
        for (var line : quote.lines()) {
            int count = jdbc.update("""
                    INSERT INTO order_items(order_id,line_id,sku_id,price_snapshot,qty,line_total,currency,
                        master_cart_line_id,transaction_type,stock_hold_id,ndsk,nstk)
                    SELECT ?,line_id,sku_id,?,qty,?,?,master_cart_line_id,transaction_type,stock_hold_id,ndsk,nstk
                    FROM cart_items WHERE id=? AND cart_id=? AND version=? AND line_id IS NOT NULL AND TRIM(line_id)<>''
                    """, order.getId(), line.unitPrice(), line.total(), quote.currency(), line.cartLineId(),
                    cartId, line.cartLineVersion());
            if (count != 1) throw new DcException(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED);
        }
        int linked = jdbc.update("""
                INSERT INTO order_checkout_quote(order_id,cart_id,quote_id,tenant_id,maison_id,market_id,
                    selling_entity_id,release_id,trace_id,channel)
                SELECT ?,cart_id,quote_id,tenant_id,maison_id,market_id,selling_entity_id,?,?,?
                FROM checkout_quote_snapshot WHERE quote_id=? AND cart_id=? AND expires_at>UTC_TIMESTAMP(6)
                """, order.getId(), origin.releaseId(), origin.traceId(), channel, quoteId.toString(), cartId);
        if (linked != 1) throw new DcException(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED);
        if (jdbc.update("""
                UPDATE carts SET cart_status='CheckedOut',version=version+1,updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND version=? AND cart_status='InPreparation'
                """, cartId, quote.cartVersion()) != 1) throw new DcException(DcErrorCode.CONFLICT);
        capture.requestProjection(order);
        return order.getOrderNo();
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
