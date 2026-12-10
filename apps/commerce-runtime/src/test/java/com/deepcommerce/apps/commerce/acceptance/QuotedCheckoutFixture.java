package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Adjustment;
import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Line;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Synthetic pricing and persisted checkout lineage for the real Commerce HTTP tests. */
public final class QuotedCheckoutFixture {
    private QuotedCheckoutFixture() {}

    public static UUID seed(ApplicationContext api, TransactionScope scope, String number, long customer) {
        var jdbc = api.getBean(JdbcTemplate.class);
        var quotes = api.getBean(CheckoutQuoteStore.class);
        var tx = new TransactionTemplate(api.getBean(PlatformTransactionManager.class));
        return tx.execute(status -> {
            long master = cart(jdbc, scope, number + "-master", null, customer);
            long checkout = cart(jdbc, scope, number, number + "-master", customer);
            long product = item(jdbc, scope, master, checkout, "fixture-product", 2);
            long service = item(jdbc, scope, master, checkout, "fixture-service", 1);
            var quote = new QuoteSnapshot(checkout, 0, "CNY", "test-provider", "fixture-price-release",
                    RoundingMode.HALF_EVEN, Instant.now().plusSeconds(900),
                    List.of(new Line(product, 0, "fixture-product", 2, new BigDecimal("20.00"),
                                    List.of(new Adjustment("discount", new BigDecimal("-3.00")),
                                            new Adjustment("tax", BigDecimal.ONE))),
                            new Line(service, 0, "fixture-service", 1, BigDecimal.ONE, List.of())),
                    List.of(new Adjustment("shipping", new BigDecimal("2.50"))));
            return quotes.capture(scope, quote);
        });
    }

    public static UUID expiredCopy(JdbcTemplate jdbc, UUID active) {
        UUID expired = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO checkout_quote_snapshot (quote_id,cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,
                    cart_version,currency,price_source,price_version,rounding_mode,created_at,expires_at,total_amount,breakdown)
                SELECT ?,cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,cart_version,currency,
                    price_source,price_version,rounding_mode,TIMESTAMPADD(SECOND,-90,UTC_TIMESTAMP(6)),
                    TIMESTAMPADD(SECOND,-30,UTC_TIMESTAMP(6)),total_amount,breakdown
                FROM checkout_quote_snapshot WHERE quote_id=?
                """, expired.toString(), active.toString());
        return expired;
    }

    public static void clear(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM order_checkout_quote");
        jdbc.update("DELETE FROM checkout_quote_snapshot");
        jdbc.update("DELETE FROM checkout_cart_lineage");
        jdbc.update("DELETE FROM cart_items");
        jdbc.update("DELETE FROM cart_ownership");
        jdbc.update("DELETE FROM carts");
    }

    private static long cart(JdbcTemplate jdbc, TransactionScope scope, String number, String master, long customer) {
        jdbc.update("""
                INSERT INTO carts (cart_no, type, master_cart_id,cart_status,channel,currency,customer_id,total_amount)
                VALUES (?,?,?,'InPreparation','WEB','CNY',?,'0.01')
                """, number, master == null ? "OnlineSales" : "Checkout", master, Long.toString(customer));
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (?,?,?,?,?,?,0)
                """, id, number, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
        return id;
    }

    private static long item(JdbcTemplate jdbc, TransactionScope scope, long master, long checkout, String sku, int qty) {
        jdbc.update("""
                INSERT INTO cart_items (cart_id,line_id,sku_id,qty,line_status,unit_price_amount,unit_price_currency)
                VALUES (?,?,?,?,'CheckedOut','0.01','CNY')
                """, master, "m-" + sku, sku, qty);
        long masterLine = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("""
                INSERT INTO cart_items (cart_id,line_id,sku_id,qty,line_status,unit_price_amount,unit_price_currency,master_cart_line_id)
                VALUES (?,?,?,?,'Open','0.01','CNY',?)
                """, checkout, "c-" + sku, sku, qty, "m-" + sku);
        long checkoutLine = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("""
                INSERT INTO checkout_cart_lineage (checkout_line_id,checkout_cart_id,master_line_id,master_cart_id,
                    tenant_id,maison_id,market_id,selling_legal_entity_id,quantity)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, checkoutLine, checkout, masterLine, master, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value(), qty);
        return checkoutLine;
    }
}
