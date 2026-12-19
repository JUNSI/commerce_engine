package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteAccess;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.fasterxml.jackson.core.JsonGenerator;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Persists and resolves quote facts inside the already-authorized Commerce checkout transaction. */
@Component
@Profile("commerce-api")
@Transactional(propagation = Propagation.MANDATORY)
class CheckoutQuoteStore {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final CommerceOwnershipOperations ownership;

    @PersistenceContext
    private EntityManager entities;

    CheckoutQuoteStore(NamedParameterJdbcTemplate jdbc, ObjectMapper mapper, CommerceOwnershipOperations ownership) {
        this.ownership = ownership;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    UUID capture(WriteAccess access, QuoteSnapshot quote) {
        var owner = owner(access, WriteOperation.CART_WRITE, quote.cartId());
        var cart = lockCheckout(owner);
        requireCurrentCart(cart, quote);
        UUID id = UUID.randomUUID();
        int written = jdbc.update("""
                INSERT INTO checkout_quote_snapshot (quote_id, cart_id, tenant_id, maison_id, market_id,
                    selling_entity_id, principal_key, customer_id, cart_version, currency, price_source, price_version, rounding_mode,
                    created_at, expires_at, total_amount, breakdown)
                SELECT :id, :cart, :tenant, :maison, :market, :seller, :principal, :customer, :cartVersion, :currency, :priceSource,
                    :priceVersion, :roundingMode, UTC_TIMESTAMP(6), :expires, :total, :breakdown
                WHERE :expires > UTC_TIMESTAMP(6)
                """, owner.addValue("id", id.toString()).addValue("cartVersion", quote.cartVersion())
                .addValue("currency", quote.currency()).addValue("priceSource", quote.priceSource())
                .addValue("priceVersion", quote.priceVersion()).addValue("roundingMode", quote.roundingMode().name())
                .addValue("expires", LocalDateTime.ofInstant(quote.expiresAt(), ZoneOffset.UTC))
                .addValue("total", quote.total()).addValue("breakdown", encode(new Breakdown(quote.lines(), quote.adjustments()))));
        if (written == 0) {
            throw new DcException(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED);
        }
        return id;
    }

    QuoteSnapshot resolve(WriteAccess access, long cartId, UUID quoteId) {
        var owner = owner(access, WriteOperation.ORDER_WRITE, cartId);
        var cart = lockCheckout(owner);
        var found = jdbc.query("""
                SELECT cart_version, currency, price_source, price_version, rounding_mode, expires_at,
                    total_amount, breakdown, expires_at > UTC_TIMESTAMP(6) AS fresh
                FROM checkout_quote_snapshot
                WHERE quote_id = :id AND cart_id = :cart AND tenant_id = :tenant AND maison_id = :maison
                    AND market_id = :market AND selling_entity_id = :seller
                    AND principal_key = :principal AND customer_id = :customer
                FOR UPDATE
                """, owner.addValue("id", quoteId.toString()), (row, n) -> {
            if (!row.getBoolean("fresh")) {
                throw new DcException(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED);
            }
            try {
                var breakdown = mapper.readValue(row.getString("breakdown"), Breakdown.class);
                var parsed = new QuoteSnapshot(cartId, row.getLong("cart_version"), row.getString("currency"),
                        row.getString("price_source"), row.getString("price_version"),
                        RoundingMode.valueOf(row.getString("rounding_mode")),
                        row.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        breakdown.lines(), breakdown.adjustments());
                if (parsed.total().compareTo(row.getBigDecimal("total_amount")) == 0) {
                    return parsed;
                }
            } catch (JsonProcessingException | IllegalArgumentException | NullPointerException invalid) {
                throw new IllegalStateException("Invalid persisted checkout quote", invalid);
            }
            throw new IllegalStateException("Checkout quote total does not match its breakdown");
        });
        if (found.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND);
        }
        var quote = found.get(0);
        requireCurrentCart(cart, quote);
        return quote;
    }

    private CartFacts lockCheckout(MapSqlParameterSource owner) {
        entities.flush();
        var carts = jdbc.query("""
                SELECT c.version, c.currency, c.type, c.cart_status, c.master_cart_id
                FROM cart_ownership owned JOIN carts c ON c.id = owned.cart_id
                WHERE c.id = :cart AND owned.principal_key = :principal AND owned.customer_id = :customer
                    AND BINARY owned.tenant_id = BINARY :tenant AND BINARY owned.maison_id = BINARY :maison
                    AND BINARY owned.market_id = BINARY :market AND BINARY owned.selling_entity_id = BINARY :seller
                    AND c.guest = 0 AND BINARY c.customer_id = BINARY CAST(:customer AS CHAR)
                FOR UPDATE
                """, owner, (row, n) -> {
            if (!"Checkout".equals(row.getString("type")) || !"InPreparation".equals(row.getString("cart_status"))
                    || row.getString("master_cart_id") == null) {
                throw new DcException(DcErrorCode.CONFLICT);
            }
            return new CartHeader(row.getLong("version"), row.getString("currency"));
        });
        if (carts.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND);
        }
        var current = jdbc.query("""
                SELECT item.id, item.version, item.qty, item.sku_id, item.line_status,
                    CASE WHEN parent.id IS NOT NULL AND master.id IS NOT NULL AND mo.id IS NOT NULL
                        THEN lineage.quantity END AS quantity
                FROM cart_items item LEFT JOIN checkout_cart_lineage lineage ON lineage.checkout_line_id = item.id
                    AND lineage.checkout_cart_id = item.cart_id
                    AND lineage.tenant_id = :tenant AND lineage.maison_id = :maison
                    AND lineage.market_id = :market AND lineage.selling_entity_id = :seller
                JOIN carts checkout ON checkout.id = item.cart_id
                LEFT JOIN carts master ON master.id = lineage.master_cart_id
                    AND BINARY master.cart_no = BINARY checkout.master_cart_id
                    AND BINARY master.customer_id = BINARY checkout.customer_id AND master.guest = 0
                LEFT JOIN cart_ownership mo ON mo.cart_id = master.id
                    AND mo.principal_key = :principal AND mo.customer_id = :customer
                    AND BINARY mo.tenant_id = BINARY :tenant AND BINARY mo.maison_id = BINARY :maison
                    AND BINARY mo.market_id = BINARY :market AND BINARY mo.selling_entity_id = BINARY :seller
                LEFT JOIN cart_items parent ON parent.id = lineage.master_line_id AND parent.cart_id = master.id
                    AND BINARY parent.sku_id = BINARY item.sku_id AND BINARY parent.line_id = BINARY item.master_cart_line_id
                WHERE item.cart_id = :cart ORDER BY item.id FOR UPDATE
                """, owner, (row, n) -> new LineFacts(row.getLong("id"), row.getLong("version"), row.getString("sku_id"),
                row.getObject("qty", Integer.class), row.getObject("quantity", Integer.class), row.getString("line_status")));
        return new CartFacts(carts.get(0), current);
    }

    private static void requireCurrentCart(CartFacts cart, QuoteSnapshot quote) {
        if (cart.header().version() != quote.cartVersion() || !quote.currency().equals(cart.header().currency())
                || cart.lines().size() != quote.lines().size()) {
            throw changed();
        }
        var quoted = quote.lines().stream().collect(Collectors.toMap(QuoteSnapshot.Line::cartLineId, line -> line));
        for (var line : cart.lines()) {
            var expected = quoted.get(line.id());
            if (expected == null || expected.cartLineVersion() != line.version()
                    || !expected.sku().equals(line.sku()) || !Objects.equals(expected.quantity(), line.quantity())
                    || !Objects.equals(line.quantity(), line.allocated()) || !"Open".equals(line.status())) {
                throw changed();
            }
        }
    }

    private String encode(Breakdown breakdown) {
        try {
            return mapper.writer().with(JsonGenerator.Feature.WRITE_NUMBERS_AS_STRINGS).writeValueAsString(breakdown);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not persist checkout quote", failure);
        }
    }

    private MapSqlParameterSource owner(WriteAccess access, WriteOperation operation, long cartId) {
        byte[] key = ownership.requireCheckoutCustomer(access, operation);
        var scope = access.scope();
        return new MapSqlParameterSource("cart", cartId).addValue("tenant", scope.getTenantId())
                .addValue("maison", scope.getMaisonId()).addValue("market", scope.getMarketId())
                .addValue("seller", scope.getSellingEntityId()).addValue("principal", key)
                .addValue("customer", access.customerId().orElseThrow());
    }

    private static DcException changed() {
        return new DcException(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED);
    }

    private record CartHeader(long version, String currency) {}
    private record CartFacts(CartHeader header, List<LineFacts> lines) {}
    private record LineFacts(long id, long version, String sku, Integer quantity, Integer allocated, String status) {}
    private record Breakdown(List<QuoteSnapshot.Line> lines, List<QuoteSnapshot.Adjustment> adjustments) {}
}
