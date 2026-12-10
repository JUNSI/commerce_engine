package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Adjustment;
import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Line;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CheckoutQuoteStoreTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("checkout_quote_control");
    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");
    private static final TransactionScope SCOPE = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
            new MarketId("market"), new SellingLegalEntityId("seller"));

    @Test
    void immutableQuotePinsCurrentCheckoutAndExpiredPricingLeavesItAvailable() {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", "commerce-runtime"));
        try (var context = application.run("--CE_COMMERCE_ROLE=commerce-api", "--server.port=0",
                "--server.address=127.0.0.1", "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(), "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.rabbitmq.host=" + rabbit.getHost(), "--spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbit.getAdminUsername(), "--spring.rabbitmq.password=" + rabbit.getAdminPassword())) {
            var jdbc = context.getBean(JdbcTemplate.class);
            var quotes = context.getBean(CheckoutQuoteStore.class);
            var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            seedCheckout(jdbc);
            var now = Instant.now();
            var original = quote(now.plusSeconds(900), 4, 6, 2);
            assertThatThrownBy(() -> quotes.capture(SCOPE, original)).isInstanceOf(IllegalTransactionStateException.class);
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.capture(SCOPE, quote(now.minusSeconds(30), 4, 6, 2))));

            UUID id = tx.execute(status -> quotes.capture(SCOPE, original));
            var restored = tx.execute(status -> quotes.resolve(SCOPE, 312, id));
            assertThat(restored).isEqualTo(original);
            assertThat(restored.lines().get(0).total()).isEqualByComparingTo("38.00");
            assertThat(restored.total()).isEqualByComparingTo("40.50");
            assertThat(jdbc.queryForObject("SELECT total_amount FROM carts WHERE id=312", String.class)).isEqualTo("0.01");
            assertThat(jdbc.queryForObject("SELECT total_amount FROM checkout_quote_snapshot WHERE quote_id=?",
                    BigDecimal.class, id.toString())).isEqualByComparingTo("40.50");

            var otherTenant = new TransactionScope(new TenantId("tenant-b"), SCOPE.maisonId(),
                    SCOPE.marketId(), SCOPE.sellingLegalEntityId());
            assertCode(DcErrorCode.NOT_FOUND, () -> tx.execute(status -> quotes.resolve(otherTenant, 312, id)));
            assertCode(DcErrorCode.NOT_FOUND, () -> tx.execute(status -> quotes.capture(otherTenant, original)));
            var otherSeller = new TransactionScope(SCOPE.tenantId(), SCOPE.maisonId(), SCOPE.marketId(),
                    new SellingLegalEntityId("other-seller"));
            assertCode(DcErrorCode.NOT_FOUND, () -> tx.execute(status -> quotes.resolve(otherSeller, 312, id)));
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.capture(SCOPE, quote(now.plusSeconds(900), 4, 6, 3))));

            UUID expired = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO checkout_quote_snapshot (quote_id,cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,
                        cart_version,currency,price_source,price_version,rounding_mode,created_at,expires_at,total_amount,breakdown)
                    SELECT ?,cart_id,tenant_id,maison_id,market_id,selling_legal_entity_id,cart_version,currency,
                        price_source,price_version,rounding_mode,TIMESTAMPADD(SECOND,-90,UTC_TIMESTAMP(6)),
                        TIMESTAMPADD(SECOND,-30,UTC_TIMESTAMP(6)),total_amount,breakdown
                    FROM checkout_quote_snapshot WHERE quote_id=?
                    """, expired.toString(), id.toString());
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.resolve(SCOPE, 312, expired)));
            assertThat(jdbc.queryForMap("SELECT version,cart_status FROM carts WHERE id=312"))
                    .containsEntry("version", 4L).containsEntry("cart_status", "InPreparation");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class)).isZero();
            var afterExpiry = tx.execute(status -> quotes.resolve(SCOPE, 312, id));
            assertThat(afterExpiry).isEqualTo(original);

            var rolledBack = tx.execute(status -> {
                UUID candidate = quotes.capture(SCOPE, original);
                status.setRollbackOnly();
                return candidate;
            });
            assertCode(DcErrorCode.NOT_FOUND, () -> tx.execute(status -> quotes.resolve(SCOPE, 312, rolledBack)));

            jdbc.update("UPDATE cart_items SET version=7 WHERE id=322");
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.resolve(SCOPE, 312, id)));
            UUID refreshed = tx.execute(status -> quotes.capture(SCOPE, quote(now.plusSeconds(900), 4, 7, 2)));
            assertThat(refreshed).isNotEqualTo(id);
            assertThat(jdbc.queryForObject("SELECT cart_version FROM checkout_quote_snapshot WHERE quote_id=?",
                    Long.class, id.toString())).isEqualTo(4L);
            jdbc.update("UPDATE carts SET version=5 WHERE id=312");
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.resolve(SCOPE, 312, refreshed)));

            jdbc.update("DELETE FROM checkout_cart_lineage WHERE checkout_line_id=322");
            assertCode(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED, () -> tx.execute(status -> quotes.capture(SCOPE, quote(now.plusSeconds(900), 5, 7, 2))));
        }
    }

    private static QuoteSnapshot quote(Instant expiresAt, long cartVersion, long lineVersion, int quantity) {
        return new QuoteSnapshot(312, cartVersion, "CNY", "test-pricing-provider", "release-02", RoundingMode.HALF_UP,
                expiresAt, List.of(new Line(322, lineVersion, "fixture-sku", quantity, new BigDecimal("20.00"),
                        List.of(new Adjustment("discount", new BigDecimal("-3.00")), new Adjustment("tax", BigDecimal.ONE)))),
                List.of(new Adjustment("shipping", new BigDecimal("2.50"))));
    }

    private static void seedCheckout(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO carts (id,cart_no,type,master_cart_id,cart_status,currency,total_amount,version)
                VALUES (311,'MASTER','OnlineSales',NULL,'InPreparation','CNY',NULL,0),
                       (312,'CHECKOUT','Checkout','MASTER','InPreparation','CNY','0.01',4)
                """);
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (311,'MASTER','tenant-a','maison','market','seller',0),
                       (312,'CHECKOUT','tenant-a','maison','market','seller',0)
                """);
        jdbc.update("""
                INSERT INTO cart_items (id,cart_id,line_id,sku_id,qty,line_status,unit_price_amount,unit_price_currency,version)
                VALUES (321,311,'root-line','fixture-sku',2,'CheckedOut','0.01','CNY',1),
                       (322,312,'checkout-line','fixture-sku',2,'Open','0.01','CNY',6)
                """);
        jdbc.update("""
                INSERT INTO checkout_cart_lineage (checkout_line_id,checkout_cart_id,master_line_id,master_cart_id,
                    tenant_id,maison_id,market_id,selling_legal_entity_id,quantity)
                VALUES (322,312,321,311,'tenant-a','maison','market','seller',2)
                """);
    }

    private static void assertCode(DcErrorCode expected, ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(DcException.class,
                failure -> assertThat(failure.getErrorCode()).isEqualTo(expected));
    }
}
