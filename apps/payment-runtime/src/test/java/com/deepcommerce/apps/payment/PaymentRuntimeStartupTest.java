package com.deepcommerce.apps.payment;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.domain.repository.FieldMappingRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.DiscrepancyRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import com.deepcommerce.apps.payment.ownership.PaymentMerchantAssignments;
import com.deepcommerce.apps.payment.ownership.PaymentMerchantAssignments.Assignment;
import com.deepcommerce.apps.payment.ownership.PaymentOwnershipOperations;
import com.deepcommerce.payment.PaymentApplication;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.ownership.PaymentMerchantId;
import com.deepcommerce.payment.domain.ownership.PaymentOwnership;
import com.deepcommerce.payment.domain.ownership.PaymentOwnershipRepository;
import com.deepcommerce.payment.domain.ownership.RefundOwnership;
import com.deepcommerce.payment.domain.ownership.RefundOwnershipRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.paywechatadapter.adapter.WechatPayAdapter;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rabbitmq.client.ConnectionFactory;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PaymentRuntimeStartupTest {
    private static final String INTERNAL_READ = "/internal/payment";
    private static final String READ_SETTINGS = "--ce.payment.internal-read";
    private static final String READ_ISSUER = "https://payment-read.fixture.invalid";
    private static final String READ_AUDIENCE = "payment-read";
    private static final String READ_SUBJECT = "synthetic-payment-reader";

    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("payment_runtime_control");

    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    private String virtualHost;

    @BeforeEach
    void createDisposableVhost() throws Exception {
        virtualHost = "payment-control-" + UUID.randomUUID();
        assertThat(rabbit.execInContainer("rabbitmqctl", "add_vhost", virtualHost).getExitCode()).isZero();
        assertThat(rabbit.execInContainer("rabbitmqctl", "set_permissions", "-p", virtualHost,
                rabbit.getAdminUsername(), ".*", ".*", ".*").getExitCode()).isZero();
    }

    @Test
    void startsWithOwnedSchemaAndBrokerWithoutLegacyControllersOrGovernanceRepositories() throws Exception {
        for (int start = 0; start < 2; start++) {
            try (var context = start()) {
                assertThat(context.getEnvironment().getProperty("spring.application.name")).isEqualTo("payment");
                assertThat(context.getBean(PaymentRepository.class).count()).isZero();
                assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
                assertThat(context.getBean(MessageAuditRepository.class).count()).isZero();
                assertThat(context.getBeansOfType(FieldMappingRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(DiscrepancyRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(ReconciliationTaskRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(WechatPayAdapter.class)).isEmpty();
                assertThat(context.getBeansOfType(MongoClient.class)).isEmpty();
                assertThat(context.getBeansOfType(RedisConnectionFactory.class)).isEmpty();
                assertThat(context.containsBean("paymentApplication")).isFalse();
                assertThat(context.containsBean("paymentController")).isFalse();
                assertThat(context.getBeansOfType(com.deepcommerce.platform.outbox.OutboxRelayPoller.class)).hasSize(1);
                verifyOutboxDelivery(context, context);
                var scope = new TransactionScope(new TenantId("tenant"), new MaisonId("maison"),
                        new MarketId("market"), new SellingLegalEntityId("seller"));
                assertThatThrownBy(() -> context.getBean(PaymentOwnershipOperations.class).saveNewPayment(
                        scope.tenantId(), scope, new PaymentMerchantId("merchant"), payment("NO-ASSIGNMENTS")))
                        .isInstanceOfSatisfying(DcException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(error.isRetryable()).isTrue();
                        });
                assertThat(context.getBean(PaymentRepository.class).count()).isZero();
                var jdbc = context.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("payment");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(7);
                try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
                    channel.exchangeDeclarePassive("domain.events.dlx");
                    channel.queueDeclarePassive("dlx.payment");
                }
                int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
                assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(200);
                assertThat(get(port, "/api/v1/payments").statusCode()).isEqualTo(404);
                assertThat(get(port, INTERNAL_READ + "/payments").statusCode()).isEqualTo(404);
                assertThat(get(port, "/callbacks/wechat/notify").statusCode()).isEqualTo(404);
            }
        }
    }

    @Test
    void refundKeepsItsOriginalMerchantAndExactTransactionScope() {
        try (var context = start()) {
            var scope = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
                    new MarketId("market"), new SellingLegalEntityId("seller"));
            var otherTenant = new TransactionScope(new TenantId("tenant-b"), scope.maisonId(),
                    scope.marketId(), scope.sellingLegalEntityId());
            var otherScopes = List.of(otherTenant,
                    new TransactionScope(scope.tenantId(), new MaisonId("other-maison"), scope.marketId(), scope.sellingLegalEntityId()),
                    new TransactionScope(scope.tenantId(), scope.maisonId(), new MarketId("other-market"), scope.sellingLegalEntityId()),
                    new TransactionScope(scope.tenantId(), scope.maisonId(), scope.marketId(), new SellingLegalEntityId("other-seller")));
            var merchant = new PaymentMerchantId("shared-original");
            var payments = context.getBean(PaymentOwnershipRepository.class);
            var refunds = context.getBean(RefundOwnershipRepository.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

            transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status) VALUES "
                        + "(701,'SCOPED-PAYMENT',100,'CNY','PAID'),(702,'OTHER-TENANT',100,'CNY','PAID'),"
                        + "(703,'UNRESOLVED-PAYMENT',100,'CNY','PAID')");
                jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status) VALUES "
                        + "(711,701,'SCOPED-REFUND',20,'CNY','PENDING'),(712,701,'MISMATCH-REFUND',20,'CNY','PENDING'),"
                        + "(713,703,'UNRESOLVED-REFUND',20,'CNY','PENDING')");
                var original = payments.save(new PaymentOwnership(701L, "SCOPED-PAYMENT", scope, merchant));
                payments.save(new PaymentOwnership(702L, "OTHER-TENANT", otherTenant, merchant));
                refunds.save(new RefundOwnership(711L, "SCOPED-REFUND", original));

                assertThat(refunds.findOriginalMerchant(711L, scope)).contains(merchant);
                assertThat(payments.findOwnedPayment(701L, scope)).map(PaymentOwnership::merchant).contains(merchant);
                for (var otherScope : otherScopes) {
                    assertThat(payments.findOwnedPayment(701L, otherScope)).isEmpty();
                    assertThat(refunds.findOriginalMerchant(711L, otherScope)).isEmpty();
                }
                assertThat(payments.findOwnedPayment(703L, scope)).isEmpty();
                assertThat(refunds.findOriginalMerchant(713L, scope)).isEmpty();
                assertThatThrownBy(() -> jdbc.update("INSERT INTO refund_ownership"
                        + "(refund_id,original_payment_id,version,refund_no,tenant_id) VALUES(712,702,0,'MISMATCH-REFUND','tenant-b')"))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("fk_refund_ownership_original_refund");
                assertThatThrownBy(() -> jdbc.update("INSERT INTO refund_ownership"
                        + "(refund_id,original_payment_id,version,refund_no,tenant_id) VALUES(713,703,0,'UNRESOLVED-REFUND','tenant-a')"))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("fk_refund_ownership_original_payment");
                assertThatThrownBy(() -> jdbc.update("UPDATE refunds SET payment_id=702 WHERE id=711"))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("fk_refund_ownership_original_refund");
                assertThatThrownBy(() -> jdbc.update("INSERT INTO payment_ownership"
                        + "(payment_id,tenant_id,maison_id,market_id,selling_legal_entity_id,merchant_id,version,payment_no)"
                        + " VALUES(701,'tenant-a','maison','market','seller','replacement-merchant',0,'SCOPED-PAYMENT')"))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("Duplicate entry");
                assertThat(refunds.findOriginalMerchant(711L, scope)).contains(merchant);
            });
        }
    }

    @Test
    void approvedOperationsCannotAttributeOrRefundUnownedLegacyPayments() {
        var scope = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
                new MarketId("market"), new SellingLegalEntityId("seller"));
        var merchant = new PaymentMerchantId("approved-merchant");
        try (var context = start(() -> Optional.of(new PaymentMerchantAssignments.Snapshot(Set.of(new Assignment(scope, merchant)))))) {
            var jdbc = context.getBean(JdbcTemplate.class);
            var operations = context.getBean(PaymentOwnershipOperations.class);
            try {
                jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status,third_party_tx_id) "
                        + "VALUES(97501,'UNOWNED-LEGACY-PAYMENT',100.25,'CNY','PAID','LEGACY-PSP-TX')");
                jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status) "
                        + "VALUES(97502,97501,'UNOWNED-LEGACY-REFUND',10.25,'CNY','PENDING')");
                var paymentBefore = jdbc.queryForMap("SELECT * FROM payments WHERE id=97501");
                var refundsBefore = jdbc.queryForList("SELECT * FROM refunds WHERE payment_id=97501 ORDER BY id");
                var legacyPayment = context.getBean(PaymentRepository.class).findById(97501L).orElseThrow();
                var legacyRefund = context.getBean(RefundRepository.class).findById(97502L).orElseThrow();

                assertThatThrownBy(() -> operations.saveNewPayment(scope.tenantId(), scope, merchant, legacyPayment))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> operations.saveNewRefund(scope.tenantId(), scope, legacyRefund))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> operations.saveNewRefund(scope.tenantId(), scope,
                        refund(97501L, "FORBIDDEN-LEGACY-REFUND")))
                        .isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.PAYMENT_NOT_FOUND));

                assertThat(jdbc.queryForMap("SELECT * FROM payments WHERE id=97501")).isEqualTo(paymentBefore);
                assertThat(jdbc.queryForList("SELECT * FROM refunds WHERE payment_id=97501 ORDER BY id")).isEqualTo(refundsBefore);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_ownership WHERE payment_id=97501", Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refund_ownership WHERE original_payment_id=97501", Integer.class)).isZero();
                assertThat(context.getBean(PaymentOwnershipRepository.class).findOwnedPayment(97501L, scope)).isEmpty();
                assertThat(context.getBean(RefundOwnershipRepository.class).findOriginalMerchant(97502L, scope)).isEmpty();
            } finally {
                jdbc.update("DELETE FROM refund_ownership WHERE original_payment_id=97501");
                jdbc.update("DELETE FROM refunds WHERE payment_id=97501");
                jdbc.update("DELETE FROM payment_ownership WHERE payment_id=97501");
                jdbc.update("DELETE FROM payments WHERE id=97501");
            }
        }
    }

    @Test
    void ownedPaymentWritesRequireApprovalAndRefundUsesTheOriginalMerchant() {
        var scope = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
                new MarketId("market"), new SellingLegalEntityId("shared-seller"));
        var otherTenant = new TransactionScope(new TenantId("tenant-b"), scope.maisonId(),
                scope.marketId(), scope.sellingLegalEntityId());
        var originalMerchant = new PaymentMerchantId("original-merchant");
        var replacementMerchant = new PaymentMerchantId("replacement-merchant");
        var assignments = new AtomicReference<>(Optional.of(new PaymentMerchantAssignments.Snapshot(
                Set.of(new Assignment(scope, originalMerchant), new Assignment(otherTenant, originalMerchant)))));
        try (var context = start(assignments::get)) {
            var operations = context.getBean(PaymentOwnershipOperations.class);
            var payments = context.getBean(PaymentOwnershipRepository.class);
            var refunds = context.getBean(RefundOwnershipRepository.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var payment = operations.saveNewPayment(scope.tenantId(), scope, originalMerchant,
                    payment("AUTHORIZED-PAYMENT"));
            try {
                // Each operations call commits independently; source changes cannot rewrite historical facts.
                var paymentBefore = jdbc.queryForMap("SELECT * FROM payments WHERE id=?", payment.getId());
                var ownershipBefore = jdbc.queryForMap("SELECT * FROM payment_ownership WHERE payment_id=?", payment.getId());
                assertThat(payments.findOwnedPayment(payment.getId(), scope)).isPresent();
                assignments.set(Optional.of(new PaymentMerchantAssignments.Snapshot(
                        Set.of(new Assignment(scope, replacementMerchant), new Assignment(otherTenant, replacementMerchant)))));
                var refund = operations.saveNewRefund(scope.tenantId(), scope, refund(payment.getId(), "AUTHORIZED-REFUND"));
                assertThat(refunds.findOriginalMerchant(refund.getId(), scope)).contains(originalMerchant);
                assertThat(refunds.findOriginalMerchant(refund.getId(), otherTenant)).isEmpty();
                assertThatThrownBy(() -> operations.saveNewPayment(scope.tenantId(), scope, originalMerchant,
                        payment("RETIRED-MERCHANT")))
                        .isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.saveNewPayment(otherTenant.tenantId(), scope,
                        replacementMerchant, payment("WRONG-TENANT")))
                        .isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.saveNewRefund(otherTenant.tenantId(), otherTenant,
                        refund(payment.getId(), "WRONG-TENANT-REFUND")))
                        .isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.PAYMENT_NOT_FOUND));
                var refundBefore = jdbc.queryForMap("SELECT * FROM refunds WHERE id=?", refund.getId());
                var refundOwnershipBefore = jdbc.queryForMap("SELECT * FROM refund_ownership WHERE refund_id=?", refund.getId());
                assignments.set(Optional.empty());
                assertThat(payments.findOwnedPayment(payment.getId(), scope)).map(PaymentOwnership::merchant).contains(originalMerchant);
                assertThat(refunds.findOriginalMerchant(refund.getId(), scope)).contains(originalMerchant);
                assertThat(payments.findOwnedPayment(payment.getId(), otherTenant)).isEmpty();
                assertThat(refunds.findOriginalMerchant(refund.getId(), otherTenant)).isEmpty();
                assertThat(jdbc.queryForMap("SELECT * FROM payments WHERE id=?", payment.getId())).isEqualTo(paymentBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM payment_ownership WHERE payment_id=?", payment.getId())).isEqualTo(ownershipBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM refunds WHERE id=?", refund.getId())).isEqualTo(refundBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM refund_ownership WHERE refund_id=?", refund.getId())).isEqualTo(refundOwnershipBefore);
            } finally {
                jdbc.update("DELETE FROM refund_ownership WHERE original_payment_id=?", payment.getId());
                jdbc.update("DELETE FROM refunds WHERE payment_id=?", payment.getId());
                jdbc.update("DELETE FROM payment_ownership WHERE payment_id=?", payment.getId());
                jdbc.update("DELETE FROM payments WHERE id=?", payment.getId());
            }
        }
    }

    private Payment payment(String number) {
        var payment = new Payment();
        payment.setPaymentNo(number);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("CNY");
        payment.setStatus("CREATED");
        return payment;
    }

    @Test
    void paymentAndRefundNumbersAreScopedWhileRefundFollowsTheOriginalTenant() {
        var first = new TransactionScope(new TenantId("same-number-a"), new MaisonId("maison"),
                new MarketId("market"), new SellingLegalEntityId("seller"));
        var second = new TransactionScope(new TenantId("same-number-b"), first.maisonId(),
                first.marketId(), first.sellingLegalEntityId());
        var differentMarket = new TransactionScope(first.tenantId(), first.maisonId(),
                new MarketId("different-market"), first.sellingLegalEntityId());
        var merchant = new PaymentMerchantId("shared-number-merchant");
        var assignments = new PaymentMerchantAssignments.Snapshot(Set.of(
                new Assignment(first, merchant), new Assignment(second, merchant)));
        var page = PageRequest.of(0, 1, Sort.by("id"));
        try (var context = start(() -> Optional.of(assignments))) {
            var operations = context.getBean(PaymentOwnershipOperations.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            try {
                var firstPayment = operations.saveNewPayment(first.tenantId(), first, merchant, payment("SHARED-PAY-NO"));
                var secondPayment = operations.saveNewPayment(second.tenantId(), second, merchant, payment("SHARED-PAY-NO"));
                var firstRefund = operations.saveNewRefund(first.tenantId(), first, refund(firstPayment.getId(), "SHARED-REFUND-NO"));
                var secondRefund = operations.saveNewRefund(second.tenantId(), second, refund(secondPayment.getId(), "SHARED-REFUND-NO"));
                assertThat(operations.findPaymentByNumber(first.tenantId(), first, "SHARED-PAY-NO").getId()).isEqualTo(firstPayment.getId());
                assertThat(operations.findPaymentByNumber(second.tenantId(), second, "SHARED-PAY-NO").getId()).isEqualTo(secondPayment.getId());
                assertThat(operations.findRefundByNumber(first.tenantId(), first, "SHARED-REFUND-NO").getId()).isEqualTo(firstRefund.getId());
                assertThat(operations.findRefundByNumber(second.tenantId(), second, "SHARED-REFUND-NO").getId()).isEqualTo(secondRefund.getId());
                assertThat(operations.pagePayments(first.tenantId(), first, page).getContent())
                        .extracting(Payment::getId).containsExactly(firstPayment.getId());
                assertThat(operations.pageRefunds(second.tenantId(), second, page).getContent())
                        .extracting(Refund::getId).containsExactly(secondRefund.getId());
                assertThat(operations.pageRefunds(first.tenantId(), differentMarket, page)).isEmpty();
                assertThatThrownBy(() -> operations.pagePayments(first.tenantId(), second, page))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.saveNewRefund(first.tenantId(), first, refund(secondPayment.getId(), "FOREIGN-REFUND")))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.PAYMENT_NOT_FOUND));
                assertThatThrownBy(() -> operations.saveNewPayment(first.tenantId(), first, merchant, payment("SHARED-PAY-NO")))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("uk_payment_tenant_number");
                assertThatThrownBy(() -> operations.saveNewRefund(first.tenantId(), first, refund(firstPayment.getId(), "SHARED-REFUND-NO")))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("uk_refund_tenant_number");
                assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM payments WHERE payment_no='SHARED-PAY-NO'", BigDecimal.class))
                        .isEqualByComparingTo("200.00");
                assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM refunds WHERE refund_no='SHARED-REFUND-NO'", BigDecimal.class))
                        .isEqualByComparingTo("20.00");
            } finally {
                jdbc.update("DELETE FROM refund_ownership WHERE refund_no='SHARED-REFUND-NO'");
                jdbc.update("DELETE FROM refunds WHERE refund_no='SHARED-REFUND-NO'");
                jdbc.update("DELETE FROM payment_ownership WHERE payment_no='SHARED-PAY-NO'");
                jdbc.update("DELETE FROM payments WHERE payment_no='SHARED-PAY-NO'");
            }
        }
    }

    @Test
    void actualPaymentAndRefundReadsRequireExactVerifiedScopeAndKeepOwnerDataPrivate(@TempDir Path temp) throws Exception {
        var scopeA = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
                new MarketId("market"), new SellingLegalEntityId("seller"));
        var scopeB = new TransactionScope(new TenantId("tenant-b"), scopeA.maisonId(), scopeA.marketId(), scopeA.sellingLegalEntityId());
        var otherMarket = new TransactionScope(scopeA.tenantId(), scopeA.maisonId(), new MarketId("other-market"), scopeA.sellingLegalEntityId());
        var merchant = new PaymentMerchantId("fixture-shared-merchant");
        var approved = new PaymentMerchantAssignments.Snapshot(Set.of(
                new Assignment(scopeA, merchant), new Assignment(scopeB, merchant), new Assignment(otherMarket, merchant)));
        var key = new RSAKeyGenerator(2048).keyID("payment-read-fixture").generate();
        Path keys = Files.writeString(temp.resolve("public-jwks.json"), new JWKSet(key.toPublicJWK()).toString());
        String tokenA = readToken(key, scopeA.tenantId(), List.of(READ_AUDIENCE));
        String tokenB = readToken(key, scopeB.tenantId(), List.of(READ_AUDIENCE));
        var verifierCalls = new AtomicInteger();
        var verifierStatus = new AtomicInteger(200);
        var verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifier.createContext("/verify", exchange -> {
            verifierCalls.incrementAndGet();
            int status = verifierStatus.get();
            byte[] body = (status == 200 ? "{\"active\":true,\"sub\":\"" + READ_SUBJECT + "\"}"
                    : "{\"active\":false,\"error\":\"TOKEN_REVOKED\"}").getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        verifier.start();
        var settings = new ArrayList<>(List.of("--spring.profiles.active=test", READ_SETTINGS + ".enabled=true",
                READ_SETTINGS + ".authority.issuer=" + READ_ISSUER, READ_SETTINGS + ".authority.audience=" + READ_AUDIENCE,
                READ_SETTINGS + ".authority.verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify",
                READ_SETTINGS + ".authority.public-jwks-file=" + keys));
        settings.addAll(readGrant(0, scopeA));
        settings.addAll(readGrant(1, scopeB));
        try (var context = start(() -> Optional.of(approved), settings.toArray(String[]::new))) {
            var operations = context.getBean(PaymentOwnershipOperations.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var mapper = context.getBean(ObjectMapper.class);
            try {
                var first = payment("HTTP-SHARED-PAY");
                first.setPblToken("fixture-private-pbl");
                first.setThirdPartyTradeNo("fixture-private-psp-trade");
                first.setMetadata("fixture-private-metadata");
                var a = operations.saveNewPayment(scopeA.tenantId(), scopeA, merchant, first);
                var b = operations.saveNewPayment(scopeB.tenantId(), scopeB, merchant, payment("HTTP-SHARED-PAY"));
                var neighbor = operations.saveNewPayment(otherMarket.tenantId(), otherMarket, merchant, payment("HTTP-OTHER-MARKET"));
                var second = operations.saveNewPayment(scopeA.tenantId(), scopeA, merchant, payment("HTTP-SECOND-PAY"));
                var refundA = operations.saveNewRefund(scopeA.tenantId(), scopeA, refund(a.getId(), "HTTP-SHARED-REFUND"));
                var refundB = operations.saveNewRefund(scopeB.tenantId(), scopeB, refund(b.getId(), "HTTP-SHARED-REFUND"));
                operations.saveNewRefund(otherMarket.tenantId(), otherMarket, refund(neighbor.getId(), "HTTP-OTHER-REFUND"));
                var unowned = context.getBean(PaymentRepository.class).save(payment("HTTP-UNOWNED-PAY"));
                context.getBean(RefundRepository.class).save(refund(unowned.getId(), "HTTP-UNOWNED-REFUND"));
                int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
                String queryA = scopeQuery(scopeA);
                String queryB = scopeQuery(scopeB);

                assertThat(get(port, INTERNAL_READ + "/payments" + queryA).statusCode()).isEqualTo(401);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA, "Bearer malformed").statusCode()).isEqualTo(401);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA,
                        readToken(key, scopeA.tenantId(), List.of(READ_AUDIENCE, "extra"))).statusCode()).isEqualTo(401);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA,
                        readToken(key, scopeA.tenantId(), List.of("other-audience"))).statusCode()).isEqualTo(401);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryB, tokenA).statusCode()).isEqualTo(403);
                assertThat(get(port, INTERNAL_READ + "/refunds" + scopeQuery(otherMarket), tokenA).statusCode()).isEqualTo(403);
                assertThat(get(port, INTERNAL_READ + "/payments?tenant=tenant-a", tokenA).statusCode()).isEqualTo(400);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA + "&tenant=tenant-b", tokenA).statusCode()).isEqualTo(400);
                assertThat(get(port, INTERNAL_READ + "/order-payments/11" + queryA + "&orderNumber=fixture", tokenA)
                        .statusCode()).isEqualTo(403);
                assertThat(verifierCalls.get()).isZero();

                var p1 = readJson(mapper, get(port, INTERNAL_READ + "/payments" + queryA + "&size=1", tokenA));
                assertThat(p1.path("total").asLong()).isEqualTo(2);
                assertThat(p1.path("hasNext").asBoolean()).isTrue();
                assertThat(p1.path("data").get(0).path("id").asLong()).isEqualTo(a.getId());
                var p2 = readJson(mapper, get(port, INTERNAL_READ + "/payments" + queryA + "&size=1&page=1", tokenA));
                assertThat(p2.path("data").get(0).path("id").asLong()).isEqualTo(second.getId());
                assertThat(p2.path("hasNext").asBoolean()).isFalse();
                var paymentA = readJson(mapper, get(port, INTERNAL_READ + "/payments/by-number" + queryA + "&number=HTTP-SHARED-PAY", tokenA));
                var paymentB = readJson(mapper, get(port, INTERNAL_READ + "/payments/by-number" + queryB + "&number=HTTP-SHARED-PAY", tokenB));
                assertThat(paymentA.path("id").asLong()).isEqualTo(a.getId());
                assertThat(paymentB.path("id").asLong()).isEqualTo(b.getId());
                assertThat(paymentA.toString()).doesNotContain("fixture-private", "merchant", "idempotency");
                var refundPage = readJson(mapper, get(port, INTERNAL_READ + "/refunds" + queryA, tokenA));
                assertThat(refundPage.path("total").asLong()).isOne();
                assertThat(refundPage.path("data").get(0).path("id").asLong()).isEqualTo(refundA.getId());
                var refundDetail = readJson(mapper, get(port, INTERNAL_READ + "/refunds/by-number" + queryB + "&number=HTTP-SHARED-REFUND", tokenB));
                assertThat(refundDetail.path("id").asLong()).isEqualTo(refundB.getId());
                assertThat(refundDetail.path("paymentId").asLong()).isEqualTo(b.getId());
                for (String route : List.of("/payments/by-number", "/refunds/by-number")) {
                    String suffix = route.startsWith("/payments") ? "PAY" : "REFUND";
                    for (String number : List.of("HTTP-UNOWNED-" + suffix, "HTTP-OTHER-" + (suffix.equals("PAY") ? "MARKET" : suffix))) {
                        assertThat(get(port, INTERNAL_READ + route + queryA + "&number=" + number, tokenA).statusCode()).isEqualTo(404);
                    }
                }
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA + "&size=201", tokenA).statusCode()).isEqualTo(400);
                assertThat(get(port, "/api/v1/payments", tokenA).statusCode()).isEqualTo(404);
                verifierStatus.set(401);
                assertThat(get(port, INTERNAL_READ + "/payments" + queryA, tokenA).statusCode()).isEqualTo(401);
                verifierStatus.set(503);
                assertThat(get(port, INTERNAL_READ + "/refunds" + queryA, tokenA).statusCode()).isEqualTo(503);
            } finally {
                jdbc.update("DELETE FROM refund_ownership WHERE refund_no LIKE 'HTTP-%'");
                jdbc.update("DELETE FROM refunds WHERE refund_no LIKE 'HTTP-%'");
                jdbc.update("DELETE FROM payment_ownership WHERE payment_no LIKE 'HTTP-%'");
                jdbc.update("DELETE FROM payments WHERE payment_no LIKE 'HTTP-%'");
            }
        } finally {
            verifier.stop(0);
        }
    }

    @Test
    void enabledPaymentReadsFailClosedWithoutConfiguredAuthority() throws Exception {
        try (var context = start(null, READ_SETTINGS + ".enabled=true")) {
            int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
            assertThat(get(port, INTERNAL_READ + "/payments?tenant=aa&maison=bb&market=cc&seller=dd", "Bearer fixture")
                    .statusCode()).isEqualTo(503);
        }
    }

    private static List<String> readGrant(int index, TransactionScope scope) {
        String prefix = READ_SETTINGS + ".grants[" + index + "].";
        return List.of(prefix + "subject=" + READ_SUBJECT, prefix + "tenant=" + scope.tenantId().value(),
                prefix + "maison=" + scope.maisonId().value(), prefix + "market=" + scope.marketId().value(),
                prefix + "seller=" + scope.sellingLegalEntityId().value());
    }

    private static String scopeQuery(TransactionScope scope) {
        return "?tenant=%s&maison=%s&market=%s&seller=%s".formatted(scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    private static String readToken(RSAKey key, TenantId tenant, List<String> audiences) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(READ_ISSUER).subject(READ_SUBJECT).audience(audiences)
                .claim("tenant_id", tenant.value()).jwtID(UUID.randomUUID().toString())
                .expirationTime(Date.from(Instant.now().plusSeconds(180))).build();
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        token.sign(new RSASSASigner(key));
        return "Bearer " + token.serialize();
    }

    private static JsonNode readJson(ObjectMapper mapper, HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return mapper.readTree(response.body());
    }

    private Refund refund(long originalPayment, String number) {
        var refund = new Refund();
        refund.setRefundNo(number);
        refund.setPaymentId(originalPayment);
        refund.setAmount(new BigDecimal("10.00"));
        refund.setCurrency("CNY");
        refund.setStatus("PENDING");
        return refund;
    }

    @Test
    void refusesAnIncompatibleExistingDeadLetterExchangeDuringStartup() throws Exception {
        try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare("domain.events.dlx", "direct", true);
        }
        assertThatThrownBy(() -> {
            try (var ignored = start()) {
                throw new AssertionError("The runtime must not start on an incompatible exchange");
            }
        }).hasStackTraceContaining("PRECONDITION_FAILED").hasStackTraceContaining("inequivalent arg 'type'");
        try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare("domain.events.dlx", "direct", true);
        }
    }

    @Test
    void unsafeLegacySettingsFailBeforeAttemptingADataSourceConnection() {
        for (String override : new String[]{"spring.config.name=application",
                "spring.jpa.hibernate.ddl-auto=update",
                "spring.sql.init.mode=always", "spring.main.allow-bean-definition-overriding=true",
                "spring.main.lazy-initialization=true",
                "spring.jpa.properties.hibernate.hbm2ddl.auto=create",
                "spring.jpa.properties.hibernate.default_catalog=legacy_db",
                "spring.jpa.properties.jakarta.persistence.schema-generation.database.action=drop-and-create",
                "grpc.server.port=19082"}) {
            String property = override.substring(0, override.indexOf('='));
            assertThatThrownBy(() -> {
                try (var ignored = PaymentRuntimeApplication.application().run("--server.port=0",
                        "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database", "--" + override)) {
                    throw new AssertionError("Unsafe runtime settings must prevent startup");
                }
            }).hasStackTraceContaining("Payment runtime").hasStackTraceContaining(property);
        }
    }

    @Test
    void bracketNotationForNativeJpaPropertiesIsAlsoRejected() {
        assertThatThrownBy(() -> {
            try (var ignored = PaymentRuntimeApplication.application().run("--server.port=0",
                    "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database",
                    "--spring.jpa.properties[hibernate.hbm2ddl.auto]=create")) {
                throw new AssertionError("Unsafe native Hibernate settings must prevent startup");
            }
        }).hasStackTraceContaining("Payment runtime forbids setting spring.jpa.properties.hibernate.hbm2ddl.auto");
    }

    @Test
    void oldPaymentBootstrapKeepsItsExistingJpaScope() {
        String ownershipPackage = PaymentOwnership.class.getPackageName();
        assertThat(PaymentApplication.class.getAnnotation(EntityScan.class).basePackages())
                .noneMatch(base -> ownershipPackage.equals(base) || ownershipPackage.startsWith(base + "."));
        assertThat(PaymentApplication.class.getAnnotation(EnableJpaRepositories.class).basePackages())
                .noneMatch(base -> ownershipPackage.equals(base) || ownershipPackage.startsWith(base + "."));
    }

    private ConfigurableApplicationContext start() {
        return start(null);
    }

    private ConfigurableApplicationContext start(PaymentMerchantAssignments assignments, String... extra) {
        var application = PaymentRuntimeApplication.application();
        if (assignments != null) {
            application.addInitializers(context -> context.getBeanFactory().registerSingleton(
                    "testApprovedPaymentMerchantAssignments", assignments));
        }
        var settings = new ArrayList<>(List.of(
                "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.rabbitmq.host=" + rabbit.getHost(),
                "--spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbit.getAdminPassword(),
                "--spring.rabbitmq.virtual-host=" + virtualHost));
        settings.addAll(List.of(extra));
        return application.run(settings.toArray(String[]::new));
    }

    private ConnectionFactory broker() {
        var factory = new ConnectionFactory();
        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());
        factory.setVirtualHost(virtualHost);
        return factory;
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        return get(port, path, null);
    }

    private HttpResponse<String> get(int port, String path, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(java.time.Duration.ofSeconds(5));
        if (bearer != null) {
            request.header("Authorization", bearer);
        }
        return HttpClient.newHttpClient().send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Exercise the normal application beans and owned DB/broker, including the writer's transaction proxy. */
    private static void verifyOutboxDelivery(org.springframework.context.ApplicationContext writerContext,
                                             org.springframework.context.ApplicationContext relayContext) {
        var admin = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitAdmin.class);
        var rabbit = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        var queue = "runtime-outbox-" + java.util.UUID.randomUUID();
        admin.declareQueue(new org.springframework.amqp.core.Queue(queue, false));
        admin.declareBinding(new org.springframework.amqp.core.Binding(queue,
                org.springframework.amqp.core.Binding.DestinationType.QUEUE, "domain.events", queue, null));
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                writerContext.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var writer = writerContext.getBean(com.deepcommerce.platform.outbox.OutboxWriter.class);
        var event = tx.execute(status -> writer.append(new com.deepcommerce.platform.outbox.OutboxCreationFacts(
                "runtime-fixture-tenant", "runtime-fixture-source", 1L, "runtime-origin-trace", "synthetic-approved-release",
                null, null, null, null), "fixture", "runtime-aggregate", "fixture.runtime.v1", "{}", queue));
        try {
            relayContext.getBean(com.deepcommerce.platform.outbox.OutboxRelayPoller.class).pollAndRelay();
            var message = rabbit.receive(queue, 5000);
            assertThat(message).isNotNull();
            assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.getEventId());
            assertThat(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("runtime-fixture-tenant", "runtime-origin-trace", "synthetic-approved-release");
            assertThat(writerContext.getBean(com.deepcommerce.platform.outbox.OutboxEventRepository.class)
                    .findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
            var scheduler = relayContext.getBean(org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class);
            assertThat(scheduler.getScheduledTasks()).hasSize(1);
            // Prove the normal owner beans share an atomic Inbox transaction, including across API/Worker contexts.
            var inboxId = "inbox-" + java.util.UUID.randomUUID();
            var envelope = io.cloudevents.core.builder.CloudEventBuilder.v1().withId(inboxId)
                    .withSource(java.net.URI.create("/runtime-inbox-fixture")).withSubject(inboxId)
                    .withType("fixture.inbox.v1").withExtension("tenantid", "runtime-fixture-tenant")
                    .withExtension("aggregateversion", "1").build();
            var ownerJdbc = writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            try {
                assertThat(writerContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored ->
                                ownerJdbc.update("INSERT INTO idempotency_records(idempotency_key,in_flight,expires_at) "
                                        + "VALUES(?,false,TIMESTAMPADD(HOUR,1,UTC_TIMESTAMP(3)))", inboxId)))
                        .isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.APPLIED);
                assertThat(relayContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored -> {
                            throw new IllegalStateException("Duplicate handler must not run");
                        })).isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.DUPLICATE);
                assertThat(ownerJdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE idempotency_key=?",
                        Integer.class, inboxId)).isEqualTo(1);
            } finally {
                ownerJdbc.update("DELETE FROM consumed_events WHERE event_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND handler_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM inbox_aggregate_versions WHERE aggregate_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND consumer_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM idempotency_records WHERE idempotency_key=?", inboxId);
            }
        } finally {
            admin.deleteQueue(queue);
            writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class)
                    .update("DELETE FROM outbox_events WHERE event_id=?", event.getEventId());
        }
    }
}
