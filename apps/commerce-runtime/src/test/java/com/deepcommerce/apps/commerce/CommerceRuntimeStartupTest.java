package com.deepcommerce.apps.commerce;

import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.CheckoutCustomerAssignment;
import com.deepcommerce.apps.commerce.ownership.CommerceCheckoutCarts;
import com.deepcommerce.apps.commerce.ownership.CommerceCheckoutCarts.Selection;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.CommerceOrderReporting;
import com.deepcommerce.apps.commerce.ownership.CommerceOrderExportJobs;
import com.deepcommerce.apps.commerce.ownership.CommerceOrderExportWorker;
import com.deepcommerce.apps.commerce.ownership.OrderExportArtifacts;
import com.deepcommerce.apps.commerce.ownership.CommerceSagaOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.cart.CartApplication;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.order.OrderApplication;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderLineStockReference;
import com.deepcommerce.order.domain.ownership.OrderLineStockSnapshot;
import com.deepcommerce.order.domain.ownership.OrderLineStockSnapshotRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.order.domain.ownership.OrderReportRow;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.store.domain.repository.StoreRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.persistence.EntityManagerFactory;
import net.javacrumbs.shedlock.core.LockProvider;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.FilterWriter;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.net.URI;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CommerceRuntimeStartupTest {
    private static final String GUEST_ISSUER = "https://ce-guest.example.invalid";
    private static final TransactionScope SELLING_SCOPE = new TransactionScope(new TenantId("tenant-a"),
            new MaisonId("maison"), new MarketId("market"), new SellingLegalEntityId("shared-seller"));
    private static final TransactionScope OTHER_TENANT_SCOPE = new TransactionScope(new TenantId("tenant-b"),
            SELLING_SCOPE.maisonId(), SELLING_SCOPE.marketId(), SELLING_SCOPE.sellingLegalEntityId());
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("commerce_runtime_control");

    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void apiAndWorkerShareOnlyTheCommerceSchemaAndActivateDifferentInfrastructure() throws Exception {
        try (var api = start("commerce-api",
                () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SELLING_SCOPE, OTHER_TENANT_SCOPE))));
             var worker = start("commerce-worker", null)) {
            verifyCommercePersistenceAndBroker(api);
            verifyCommercePersistenceAndBroker(worker);
            assertThat(api.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
            assertThat(api.getBeansOfType(LockProvider.class)).isEmpty();
            assertThat(api.getBeansOfType(OutboxRelayPoller.class)).isEmpty();
            assertThat(worker.getBeansOfType(OutboxRelayPoller.class)).hasSize(1);
            assertThat(api.getBeansOfType(com.deepcommerce.platform.outbox.OutboxWriter.class)).hasSize(1);
            assertThat(api.getBeansOfType(CommerceIdentityVerifier.class)).hasSize(1);
            assertThat(worker.getBeansOfType(CommerceIdentityVerifier.class)).isEmpty();
            assertThat(worker.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).hasSize(1);
            assertThat(worker.getBeansOfType(LockProvider.class)).hasSize(1);
            assertThat(worker.getBeansOfType(CommerceOwnershipOperations.class)).isEmpty();
            assertThat(worker.getBeansOfType(CommerceOrderReporting.class)).isEmpty();
            assertThat(api.getBeansOfType(CommerceOrderReporting.class)).hasSize(1);
            assertThat(worker.getBeansOfType(CommerceSagaOwnershipOperations.class)).isEmpty();
            assertThat(api.getBeansOfType(CommerceSagaOwnershipOperations.class)).hasSize(1);
            assertThat(worker).isNotInstanceOf(WebServerApplicationContext.class);

            assertThat(api).isInstanceOf(ServletWebServerApplicationContext.class);
            int port = ((ServletWebServerApplicationContext) api).getWebServer().getPort();
            assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(200);
            assertThat(get(port, "/api/v1/orders").statusCode()).isEqualTo(404);
            assertThat(get(port, "/internal/commerce/admin-orders").statusCode()).isEqualTo(404);
            assertThat(get(port, exportMetadataPath("", SELLING_SCOPE)).statusCode()).isEqualTo(404);
            verifyOrderOwnership(api);
            verifyAuthorizedOwnershipOperations(api);
            verifyOutboxDelivery(api, worker);
        }
    }

    @Test
    void guestAccessRequiresSignedIdentityAndExactPersistedOwnership() throws Exception {
        var signingKey = new RSAKeyGenerator(2048).keyID("runtime-guest-fixture").generate();
        var keys = new JWKSet(signingKey.toPublicJWK());
        var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                new CommerceIdentitySource.Binding(SELLING_SCOPE.tenantId(), Kind.GUEST, GUEST_ISSUER, "guest", keys),
                new CommerceIdentitySource.Binding(SELLING_SCOPE.tenantId(), Kind.CUSTOMER, GUEST_ISSUER, "customer", keys)));
        var identity = new CommerceIdentitySource() {
            @Override
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(snapshot);
            }

            @Override
            public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
                return TokenStatus.ACTIVE;
            }
        };
        try (var context = start("commerce-api",
                () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SELLING_SCOPE))), identity)) {
            var verifier = context.getBean(CommerceIdentityVerifier.class);
            var owner = verifier.authenticate(signedIdentity(signingKey, "guest", "guest-a"), SELLING_SCOPE.tenantId(), Kind.GUEST);
            var otherGuest = verifier.authenticate(signedIdentity(signingKey, "guest", "guest-A"), SELLING_SCOPE.tenantId(), Kind.GUEST);
            var customer = verifier.authenticate(signedIdentity(signingKey, "customer", "guest-a"), SELLING_SCOPE.tenantId(), Kind.CUSTOMER);
            var operations = context.getBean(CommerceOwnershipOperations.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var cart = new Cart();
            cart.setCartNo("GUEST-OWNER-CART");
            var order = draftOrder("GUEST-OWNER-ORDER");
            var preexisting = draftOrder("PREEXISTING-GUEST-ORDER");
            try {
                operations.saveNewGuestCart(owner, SELLING_SCOPE, cart);
                operations.saveNewGuestOrder(owner, SELLING_SCOPE, order);
                operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, preexisting);
                jdbc.update("UPDATE orders SET guest = TRUE WHERE id = ?", preexisting.getId());
                assertThat(operations.findGuestCart(owner, SELLING_SCOPE, cart.getId()).getGuest()).isTrue();
                assertThat(operations.findGuestOrder(owner, SELLING_SCOPE, order.getId()).getGuest()).isTrue();
                assertThat(jdbc.queryForObject("SELECT LENGTH(guest_owner_key) FROM cart_ownership WHERE cart_id=?",
                        Integer.class, cart.getId())).isEqualTo(32);
                assertThat(operations.findGuestOrder(
                        verifier.authenticate(signedIdentity(signingKey, "guest", "guest-a"), SELLING_SCOPE.tenantId(), Kind.GUEST),
                        SELLING_SCOPE, order.getId()).getId()).isEqualTo(order.getId());

                assertThatThrownBy(() -> operations.findGuestCart(otherGuest, SELLING_SCOPE, cart.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                assertThatThrownBy(() -> operations.findGuestOrder(otherGuest, SELLING_SCOPE, order.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                assertThatThrownBy(() -> operations.findGuestOrder(owner, SELLING_SCOPE, preexisting.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                assertThatThrownBy(() -> operations.findGuestOrder(owner, OTHER_TENANT_SCOPE, order.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.findGuestCart(customer, SELLING_SCOPE, cart.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                var otherMaison = new TransactionScope(SELLING_SCOPE.tenantId(), new MaisonId("other-maison"),
                        SELLING_SCOPE.marketId(), SELLING_SCOPE.sellingLegalEntityId());
                assertThatThrownBy(() -> operations.findGuestCart(owner, otherMaison, cart.getId()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                var attached = new Cart();
                attached.setMasterCartId(cart.getCartNo());
                assertThatThrownBy(() -> operations.saveNewGuestCart(otherGuest, SELLING_SCOPE, attached))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
                var linkedLineCart = new Cart();
                linkedLineCart.setCartNo("CART-WITH-UNVERIFIED-LINE");
                var linkedLine = new CartItem();
                linkedLine.setCart(linkedLineCart);
                linkedLine.setLineId("FOREIGN-LINE");
                linkedLine.setCheckoutCartLineId(cart.getCartNo());
                linkedLineCart.getItems().add(linkedLine);
                assertThatThrownBy(() -> operations.saveNewGuestCart(otherGuest, SELLING_SCOPE, linkedLineCart))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE cart_no=?", Integer.class,
                        linkedLineCart.getCartNo())).isZero();
                var anonymous = draftOrder("UNVERIFIED-GUEST-ORDER");
                anonymous.setGuest(true);
                assertThatThrownBy(() -> operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, anonymous))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThat(anonymous.getId()).isNull();
            } finally {
                jdbc.update("DELETE FROM cart_ownership WHERE cart_id=?", cart.getId());
                jdbc.update("DELETE FROM carts WHERE id=?", cart.getId());
                jdbc.update("DELETE FROM order_ownership WHERE order_id IN (?, ?)", order.getId(), preexisting.getId());
                jdbc.update("DELETE FROM orders WHERE id IN (?, ?)", order.getId(), preexisting.getId());
            }
        }
    }

    @Test
    void checkoutSplitKeepsBuyerLineageVersionsAndQuantitiesAtomic() throws Exception {
        var signingKey = new RSAKeyGenerator(2048).keyID("runtime-checkout-fixture").generate();
        var keys = new JWKSet(signingKey.toPublicJWK());
        var identity = new CommerceIdentitySource() {
            @Override
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(new Snapshot(List.of(
                        new Binding(SELLING_SCOPE.tenantId(), Kind.GUEST, GUEST_ISSUER, "guest", keys),
                        new Binding(SELLING_SCOPE.tenantId(), Kind.CUSTOMER, GUEST_ISSUER, "customer", keys))));
            }

            @Override
            public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
                return TokenStatus.ACTIVE;
            }
        };
        CheckoutCustomerAssignment customer = (caller, scope) -> "retail-member".equals(caller.subject())
                ? Optional.of("business-customer-a") : Optional.of("business-customer-b");
        try (var context = start("commerce-api",
                () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SELLING_SCOPE, OTHER_TENANT_SCOPE))),
                identity, null, null, customer)) {
            var verifier = context.getBean(CommerceIdentityVerifier.class);
            var owner = verifier.authenticate(signedIdentity(signingKey, "guest", "buyer"), SELLING_SCOPE.tenantId(), Kind.GUEST);
            var other = verifier.authenticate(signedIdentity(signingKey, "guest", "Buyer"), SELLING_SCOPE.tenantId(), Kind.GUEST);
            var member = verifier.authenticate(signedIdentity(signingKey, "customer", "retail-member"),
                    SELLING_SCOPE.tenantId(), Kind.CUSTOMER);
            var differentMember = verifier.authenticate(signedIdentity(signingKey, "customer", "business-customer-a"),
                    SELLING_SCOPE.tenantId(), Kind.CUSTOMER);
            var operations = context.getBean(CommerceOwnershipOperations.class);
            var splits = context.getBean(CommerceCheckoutCarts.class);
            var jdbc = context.getBean(JdbcTemplate.class);
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var guest = checkoutFixtureCart("P011-GUEST");
            var original = checkoutFixtureLine(guest, "merchandise", 4, "12.34", null);
            var registered = checkoutFixtureCart("P011-MEMBER");
            registered.setCustomerId("business-customer-a");
            registered.setBoutiqueCode("fixture-boutique");
            registered.setShippingAddressSnapshot("{\"fixture\":true}");
            var product = checkoutFixtureLine(registered, "merchandise", 2, "31.98", null);
            var vas = checkoutFixtureLine(registered, "service", 2, null, product.getLineId());
            try {
                operations.saveNewGuestCart(owner, SELLING_SCOPE, guest);
                operations.saveNewCart(SELLING_SCOPE.tenantId(), SELLING_SCOPE, registered);
                var attempt = List.of(new Selection(original.getId(), 2, original.getVersion()));
                assertCheckoutError(DcErrorCode.NOT_FOUND, () -> splits.split(other, SELLING_SCOPE, guest.getId(), attempt));
                assertCheckoutError(DcErrorCode.FORBIDDEN, () -> splits.split(owner, OTHER_TENANT_SCOPE, guest.getId(), attempt));

                var independent = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
                independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                var carts = context.getBean(CartRepository.class);
                assertCheckoutError(DcErrorCode.CONFLICT, () -> transaction.executeWithoutResult(status -> {
                    Cart preloaded = carts.findById(guest.getId()).orElseThrow();
                    assertThat(preloaded.getCartStatus()).isEqualTo("InPreparation");
                    independent.executeWithoutResult(update -> jdbc.update(
                            "UPDATE carts SET cart_status='CheckedOut',version=version+1 WHERE id=?", guest.getId()));
                    assertThat(preloaded.getCartStatus()).isEqualTo("InPreparation");
                    splits.split(owner, SELLING_SCOPE, guest.getId(), attempt);
                }));
                jdbc.update("UPDATE carts SET cart_status='InPreparation',version=version+1 WHERE id=?", guest.getId());
                assertCheckoutError(DcErrorCode.CONFLICT, () -> transaction.executeWithoutResult(status -> {
                    Cart preloaded = carts.findById(guest.getId()).orElseThrow();
                    assertThat(preloaded.getReservationExpiryDate()).isNull();
                    independent.executeWithoutResult(update -> jdbc.update(
                            "UPDATE carts SET reservation_expiry_date=DATE_ADD(NOW(), INTERVAL 1 DAY),version=version+1 WHERE id=?",
                            guest.getId()));
                    assertThat(preloaded.getReservationExpiryDate()).isNull();
                    splits.split(owner, SELLING_SCOPE, guest.getId(), attempt);
                }));
                jdbc.update("UPDATE carts SET reservation_expiry_date=NULL,version=version+1 WHERE id=?", guest.getId());
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE master_cart_id=?",
                        Integer.class, guest.getCartNo())).isZero();

                transaction.executeWithoutResult(status -> {
                    long rolledBack = splits.split(owner, SELLING_SCOPE, guest.getId(), attempt);
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM checkout_cart_lineage WHERE checkout_cart_id=?",
                            Integer.class, rolledBack)).isOne();
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE master_cart_id=?",
                        Integer.class, guest.getCartNo())).isZero();
                assertThat(jdbc.queryForObject("SELECT version FROM cart_items WHERE id=?", Long.class,
                        original.getId())).isEqualTo(original.getVersion());

                var pool = Executors.newFixedThreadPool(2);
                var ready = new CountDownLatch(2);
                var go = new CountDownLatch(1);
                long firstCheckout;
                try {
                    java.util.concurrent.Callable<Long> split = () -> {
                        ready.countDown();
                        if (!go.await(15, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Checkout attempts did not start together");
                        }
                        return splits.split(owner, SELLING_SCOPE, guest.getId(), attempt);
                    };
                    var first = pool.submit(split);
                    var second = pool.submit(split);
                    assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
                    go.countDown();
                    var successful = new ArrayList<Long>();
                    for (var result : List.of(first, second)) {
                        try {
                            successful.add(result.get(30, TimeUnit.SECONDS));
                        } catch (ExecutionException failed) {
                            assertThat(failed.getCause()).isInstanceOfSatisfying(DcException.class,
                                    error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
                        }
                    }
                    assertThat(successful).hasSize(1);
                    firstCheckout = successful.get(0);
                } finally {
                    pool.shutdownNow();
                }
                assertThat(operations.findGuestCart(owner, SELLING_SCOPE, firstCheckout).getId()).isEqualTo(firstCheckout);
                assertCheckoutError(DcErrorCode.NOT_FOUND, () -> operations.findGuestCart(other, SELLING_SCOPE, firstCheckout));
                assertCheckoutError(DcErrorCode.CONFLICT, () -> splits.split(owner, SELLING_SCOPE, firstCheckout, attempt));
                var afterPartial = jdbc.queryForMap("SELECT version,qty,line_status FROM cart_items WHERE id=?", original.getId());
                long newVersion = (long) afterPartial.get("version");
                assertThat(newVersion).isGreaterThan(original.getVersion());
                assertThat(afterPartial).containsEntry("qty", 4).containsEntry("line_status", "Open");
                assertCheckoutError(DcErrorCode.CONFLICT, () -> splits.split(owner, SELLING_SCOPE, guest.getId(), attempt));
                assertCheckoutError(DcErrorCode.CONFLICT, () -> splits.split(owner, SELLING_SCOPE, guest.getId(),
                        List.of(new Selection(original.getId(), 3, newVersion))));
                long secondCheckout = splits.split(owner, SELLING_SCOPE, guest.getId(),
                        List.of(new Selection(original.getId(), 2, newVersion)));
                assertThat(secondCheckout).isNotEqualTo(firstCheckout);
                assertThat(jdbc.queryForList("SELECT quantity FROM checkout_cart_lineage WHERE master_line_id=?",
                        Integer.class, original.getId())).containsExactly(2, 2);
                assertThat(jdbc.queryForMap("SELECT qty,line_status,checkout_cart_line_id FROM cart_items WHERE id=?",
                        original.getId())).containsEntry("qty", 4).containsEntry("line_status", "CheckedOut")
                        .containsEntry("checkout_cart_line_id", null);

                var chosen = List.of(new Selection(product.getId(), 2, product.getVersion()),
                        new Selection(vas.getId(), 2, vas.getVersion()));
                assertCheckoutError(DcErrorCode.NOT_FOUND,
                        () -> splits.split(differentMember, SELLING_SCOPE, registered.getId(), chosen));
                assertCheckoutError(DcErrorCode.CONFLICT,
                        () -> splits.split(member, SELLING_SCOPE, registered.getId(), chosen.subList(0, 1)));
                assertCheckoutError(DcErrorCode.CONFLICT, () -> splits.split(member, SELLING_SCOPE, registered.getId(),
                        List.of(chosen.get(0), new Selection(vas.getId(), 1, vas.getVersion()))));
                assertCheckoutError(DcErrorCode.CONFLICT, () -> splits.split(member, SELLING_SCOPE, registered.getId(),
                        List.of(new Selection(product.getId(), 1, product.getVersion()), chosen.get(1))));
                assertCheckoutError(DcErrorCode.INVALID_REQUEST,
                        () -> splits.split(member, SELLING_SCOPE, registered.getId(), chosen));
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE master_cart_id=?",
                        Integer.class, registered.getCartNo())).isZero();
                jdbc.update("UPDATE cart_items SET unit_price_amount='0.00' WHERE id=?", vas.getId());
                assertCheckoutError(DcErrorCode.NOT_FOUND, () -> transaction.executeWithoutResult(status -> {
                    Cart pending = carts.findById(registered.getId()).orElseThrow();
                    pending.setCustomerId("business-customer-b");
                    splits.split(member, SELLING_SCOPE, registered.getId(), chosen);
                }));
                assertThat(jdbc.queryForObject("SELECT customer_id FROM carts WHERE id=?", String.class,
                        registered.getId())).isEqualTo("business-customer-a");
                long memberCheckout = splits.split(member, SELLING_SCOPE, registered.getId(), chosen);
                var copied = jdbc.queryForMap("""
                        SELECT customer_id,boutique_code,shipping_address_snapshot,total_amount,payment_id
                        FROM carts WHERE id=?
                        """, memberCheckout);
                assertThat(copied).containsEntry("customer_id", "business-customer-a")
                        .containsEntry("boutique_code", "fixture-boutique").containsEntry("total_amount", null)
                        .containsEntry("payment_id", null);
                assertThat(copied.get("shipping_address_snapshot")).isEqualTo(registered.getShippingAddressSnapshot());
                var copy = jdbc.queryForMap("""
                        SELECT merchant.line_id AS new_line, merchant.unit_price_amount, service.parent_line_id,
                            service.unit_price_amount AS service_price, original.checkout_cart_line_id
                        FROM checkout_cart_lineage link
                        JOIN cart_items merchant ON link.checkout_line_id=merchant.id
                        JOIN cart_items original ON link.master_line_id=original.id
                        JOIN cart_items service ON service.cart_id=link.checkout_cart_id
                        WHERE link.checkout_cart_id=? AND link.master_line_id=? AND service.master_cart_line_id=?
                        """, memberCheckout, product.getId(), vas.getLineId());
                assertThat(copy).containsEntry("parent_line_id", copy.get("new_line"))
                        .containsEntry("checkout_cart_line_id", copy.get("new_line"))
                        .containsEntry("unit_price_amount", "31.98").containsEntry("service_price", "0.00");
                assertThat(copy.get("new_line")).isNotEqualTo(product.getLineId());
            } finally {
                jdbc.update("""
                        DELETE FROM checkout_cart_lineage WHERE master_cart_id IN
                        (SELECT id FROM carts WHERE cart_no IN ('P011-GUEST','P011-MEMBER'))
                        """);
                for (String table : List.of("cart_items", "cart_ownership")) {
                    jdbc.update("DELETE FROM " + table + " WHERE cart_id IN "
                            + "(SELECT id FROM carts WHERE cart_no IN ('P011-GUEST','P011-MEMBER') "
                            + "OR master_cart_id IN ('P011-GUEST','P011-MEMBER'))");
                }
                jdbc.update("""
                        DELETE FROM carts WHERE cart_no IN ('P011-GUEST','P011-MEMBER')
                        OR master_cart_id IN ('P011-GUEST','P011-MEMBER')
                        """);
            }
        }
    }

    private static void assertCheckoutError(DcErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable attempt) {
        assertThatThrownBy(attempt).isInstanceOfSatisfying(DcException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private static Cart checkoutFixtureCart(String number) {
        var cart = new Cart();
        cart.setCartNo(number);
        cart.setCartStatus("InPreparation");
        cart.setCurrency("CNY");
        return cart;
    }

    private static CartItem checkoutFixtureLine(Cart cart, String id, int quantity, String amount, String parent) {
        var item = new CartItem();
        item.setCart(cart);
        item.setLineId(id);
        item.setSkuId("SKU-" + id);
        item.setQty(quantity);
        item.setLineStatus("Open");
        item.setUnitPriceAmount(amount);
        item.setUnitPriceCurrency("CNY");
        item.setParentLineId(parent);
        cart.getItems().add(item);
        return item;
    }

    private String signedIdentity(RSAKey signingKey, String audience, String subject) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(GUEST_ISSUER).audience(audience).subject(subject)
                        .jwtID(java.util.UUID.randomUUID().toString())
                        .expirationTime(Date.from(Instant.now().plusSeconds(90))).build());
        jwt.sign(new RSASSASigner(signingKey));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void identicalTransactionNumbersRemainIndependentAcrossTenants() throws Exception {
        var first = new TransactionScope(new TenantId("number-tenant-a"), SELLING_SCOPE.maisonId(),
                SELLING_SCOPE.marketId(), SELLING_SCOPE.sellingLegalEntityId());
        var second = new TransactionScope(new TenantId("number-tenant-b"), first.maisonId(),
                first.marketId(), first.sellingLegalEntityId());
        var otherMaison = new TransactionScope(first.tenantId(), new MaisonId("number-other-maison"),
                first.marketId(), first.sellingLegalEntityId());
        var signingKey = new RSAKeyGenerator(2048).keyID("runtime-number-fixture").generate();
        var keys = new JWKSet(signingKey.toPublicJWK());
        var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.SERVICE, GUEST_ISSUER, "number-a", keys),
                new CommerceIdentitySource.Binding(second.tenantId(), Kind.SERVICE, GUEST_ISSUER, "number-b", keys),
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.CUSTOMER, GUEST_ISSUER, "number-customer", keys)));
        var identity = new CommerceIdentitySource() {
            @Override
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(snapshot);
            }

            @Override
            public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
                return TokenStatus.ACTIVE;
            }
        };
        String sharedNumber = "SHARED-NUMBER-P006";
        String extraNumber = "EXTRA-NUMBER-P006";
        var page = PageRequest.of(0, 1, Sort.by("id"));
        var assignments = new AtomicReference<>(Optional.of(
                new SellingScopeAssignments.Snapshot(Set.of(first, second, otherMaison))));
        try (var api = start("commerce-api", assignments::get, identity)) {
            var verifier = api.getBean(CommerceIdentityVerifier.class);
            var serviceA = verifier.authenticate(signedIdentity(signingKey, "number-a", "service-a"), first.tenantId(), Kind.SERVICE);
            var serviceB = verifier.authenticate(signedIdentity(signingKey, "number-b", "service-b"), second.tenantId(), Kind.SERVICE);
            var customer = verifier.authenticate(signedIdentity(signingKey, "number-customer", "person-a"), first.tenantId(), Kind.CUSTOMER);
            var operations = api.getBean(CommerceOwnershipOperations.class);
            var jdbc = api.getBean(JdbcTemplate.class);
            try {
                var firstDraft = draftOrder(sharedNumber);
                firstDraft.setCustomerId(555L);
                var firstOrder = operations.saveNewOrderForService(serviceA, first, firstDraft);
                var secondDraft = draftOrder(sharedNumber);
                secondDraft.setCustomerId(555L);
                secondDraft.setTotalAmount(new BigDecimal("98.76"));
                var secondOrder = operations.saveNewOrderForService(serviceB, second, secondDraft);
                var firstCart = operations.saveNewCartForService(serviceA, first, newCart(sharedNumber));
                var secondCart = operations.saveNewCartForService(serviceB, second, newCart(sharedNumber));
                operations.saveNewOrderForService(serviceA, first, draftOrder(extraNumber));
                operations.saveNewCartForService(serviceA, first, newCart(extraNumber));
                jdbc.update("INSERT INTO carts(cart_no) VALUES (?)", sharedNumber);
                jdbc.update("INSERT INTO orders(order_no,channel,status,total_amount,currency) VALUES (?,'WEB','DRAFT',1,'CNY')",
                        sharedNumber);

                assertThat(operations.findOrderByNumber(serviceA, first, sharedNumber).getId()).isEqualTo(firstOrder.getId());
                assertThat(operations.findOrderByNumber(serviceB, second, sharedNumber).getId()).isEqualTo(secondOrder.getId());
                assertThat(operations.findCartByNumber(serviceA, first, sharedNumber).getId()).isEqualTo(firstCart.getId());
                assertThat(operations.findCartByNumber(serviceB, second, sharedNumber).getId()).isEqualTo(secondCart.getId());
                assertThat(operations.pageOrders(serviceA, first, page).getTotalElements()).isEqualTo(2);
                assertThat(operations.pageCarts(serviceA, first, page).getTotalElements()).isEqualTo(2);
                assertThat(operations.pageOrders(serviceB, second, page).getContent())
                        .extracting(Order::getId).containsExactly(secondOrder.getId());
                assertThat(operations.pageCarts(serviceB, second, page).getContent())
                        .extracting(Cart::getId).containsExactly(secondCart.getId());
                assertThatThrownBy(() -> operations.findOrderByNumber(serviceA, otherMaison, sharedNumber))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                assertThatThrownBy(() -> operations.findCartByNumber(serviceA, second, sharedNumber))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.pageOrders(customer, first, page))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.saveNewOrderForService(serviceA, otherMaison, draftOrder(sharedNumber)))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("uk_order_tenant_number");
                assertThatThrownBy(() -> operations.saveNewCartForService(serviceA, first, newCart(sharedNumber)))
                        .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                        .hasStackTraceContaining("uk_cart_tenant_number");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE order_no=?", Integer.class, sharedNumber)).isEqualTo(3);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE cart_no=?", Integer.class, sharedNumber)).isEqualTo(3);

                assignments.set(Optional.of(new SellingScopeAssignments.Snapshot(Set.of(second, otherMaison))));
                assertThat(operations.findOrderByNumber(serviceA, first, sharedNumber).getId()).isEqualTo(firstOrder.getId());
                assertThatThrownBy(() -> operations.saveNewOrderForService(serviceA, first, draftOrder(extraNumber)))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));

                assignments.set(Optional.empty());
                assertThat(operations.findCartByNumber(serviceA, first, sharedNumber).getId()).isEqualTo(firstCart.getId());
                assertThat(operations.pageOrders(serviceA, first, page).getTotalElements()).isEqualTo(2);
                assertThat(operations.pageCarts(serviceA, first, page).getTotalElements()).isEqualTo(2);
                assertThatThrownBy(() -> operations.saveNewCartForService(serviceA, first, newCart(extraNumber)))
                        .isInstanceOfSatisfying(DcException.class, e -> {
                            assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(e.isRetryable()).isTrue();
                        });

                var reporting = api.getBean(CommerceOrderReporting.class);
                var filter = new OrderReportFilter(sharedNumber, "DRAFT", 555L,
                        firstOrder.getCreatedAt().minusSeconds(60), firstOrder.getCreatedAt().plusSeconds(60));
                assertThat(reporting.search(serviceA, first, filter, 0, 1)).extracting(OrderReportRow::id)
                        .containsExactly(firstOrder.getId());
                assertThat(reporting.search(serviceB, second, filter, 0, 1)).extracting(OrderReportRow::id)
                        .containsExactly(secondOrder.getId());
                assertThat(reporting.search(serviceA, otherMaison, filter, 0, 1)).isEmpty();
                assertThatThrownBy(() -> reporting.search(customer, first, filter, 0, 1))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                var all = new OrderReportFilter(null, null, null, null, null);
                var exportJobs = api.getBean(CommerceOrderExportJobs.class);
                assertThatThrownBy(() -> exportJobs.submit(serviceA, first, all))
                        .isInstanceOfSatisfying(DcException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(error.isRetryable()).isTrue();
                        });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_csv_export_scope", Integer.class)).isZero();
                var firstPage = reporting.search(serviceA, first, all, 0, 1);
                assertThat(firstPage.hasNext()).isTrue();
                var next = reporting.search(serviceA, first, all, firstPage.getContent().get(0).id(), 1);
                assertThat(next).extracting(OrderReportRow::orderNumber).containsExactly(extraNumber);
                assertThat(next.hasNext()).isFalse();

                try (var csv = new StringWriter()) {
                    assertThat(reporting.writeCsv(serviceA, first, filter, csv)).isEqualTo(1);
                    assertThat(csv.toString()).contains("\"" + sharedNumber + "\"", ",12.34,\"CNY\",")
                            .doesNotContain(",98.76,", ",1.00,", extraNumber);
                }
                try (var csv = new StringWriter()) {
                    assertThatThrownBy(() -> reporting.writeCsv(serviceA, second, filter, csv))
                            .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                    assertThat(csv.toString()).isEmpty();
                }
                try (var failing = new StagingFailure()) {
                    assertThatThrownBy(() -> reporting.writeCsv(serviceA, first, filter, failing))
                            .isInstanceOf(IOException.class).hasMessage("Export staging unavailable");
                }
                verifyExportUsesOneSnapshot(reporting, serviceA, first, jdbc, api.getBean(PlatformTransactionManager.class));
            } finally {
                jdbc.update("DELETE FROM order_ownership WHERE order_no IN (?,?)", sharedNumber, extraNumber);
                jdbc.update("DELETE FROM cart_ownership WHERE cart_no IN (?,?)", sharedNumber, extraNumber);
                jdbc.update("DELETE FROM orders WHERE order_no IN (?,?)", sharedNumber, extraNumber);
                jdbc.update("DELETE FROM carts WHERE cart_no IN (?,?)", sharedNumber, extraNumber);
            }
        }
    }

    private void verifyExportUsesOneSnapshot(CommerceOrderReporting reporting, Caller caller,
            TransactionScope scope, JdbcTemplate jdbc, PlatformTransactionManager transactions) throws IOException {
        var insertedDuringExport = new AtomicBoolean();
        String lastNumber = "REPORT-SNAPSHOT-\"end\"";
        String lateNumber = "REPORT-SNAPSHOT-LATE";
        try {
            for (int index = 0; index < 100; index++) {
                insertReportFixture(jdbc, scope, "REPORT-SNAPSHOT-" + index);
            }
            insertReportFixture(jdbc, scope, lastNumber);
            try (var csv = new StringWriter() {
                @Override
                public void write(String value) {
                    super.write(value);
                    if (value.contains("REPORT-SNAPSHOT-0") && insertedDuringExport.compareAndSet(false, true)) {
                        CompletableFuture.runAsync(() -> insertReportFixture(jdbc, scope, lateNumber))
                                .orTimeout(10, TimeUnit.SECONDS).join();
                    }
                }
            }) {
                var filter = new OrderReportFilter(null, "REPORT_FIXTURE", null, null, null);
                var outer = new TransactionTemplate(transactions);
                outer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                Long written = outer.execute(status -> {
                    try {
                        return reporting.writeCsv(caller, scope, filter, csv);
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                });
                assertThat(written).isEqualTo(101L);
                assertThat(insertedDuringExport).isTrue();
                assertThat(csv.toString().lines()).hasSize(102);
                assertThat(csv.toString()).contains("\"REPORT-SNAPSHOT-\"\"end\"\"\"").doesNotContain(lateNumber);
                assertThat(reporting.search(caller, scope,
                        new OrderReportFilter(lateNumber, "REPORT_FIXTURE", null, null, null), 0, 1)).hasSize(1);
            }
        } finally {
            jdbc.update("DELETE FROM order_ownership WHERE order_no LIKE 'REPORT-SNAPSHOT-%'");
            jdbc.update("DELETE FROM orders WHERE order_no LIKE 'REPORT-SNAPSHOT-%'");
        }
    }

    private static void insertReportFixture(JdbcTemplate jdbc, TransactionScope scope, String number) {
        jdbc.update("INSERT INTO orders(order_no,channel,status,total_amount,currency) VALUES (?,'WEB','REPORT_FIXTURE',1,'CNY')", number);
        jdbc.update("""
                INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                SELECT id,order_no,?,?,?,?,0 FROM orders WHERE order_no=?
                """, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), number);
    }

    private static final class StagingFailure extends java.io.Writer {
        @Override
        public void write(char[] buffer, int offset, int length) {
        }

        @Override
        public void flush() throws IOException {
            throw new IOException("Export staging unavailable");
        }

        @Override
        public void close() {
        }
    }

    @Test
    void scopedExportJobsRecoverAfterStorageFailureAndWorkerRestart(@TempDir Path spool) throws Exception {
        var first = SELLING_SCOPE;
        var second = OTHER_TENANT_SCOPE;
        var otherMaison = new TransactionScope(first.tenantId(), new MaisonId("export-other-maison"),
                first.marketId(), first.sellingLegalEntityId());
        var signingKey = new RSAKeyGenerator(2048).keyID("export-fixture").generate();
        var keys = new JWKSet(signingKey.toPublicJWK());
        var identitySnapshot = new CommerceIdentitySource.Snapshot(List.of(
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.SERVICE, GUEST_ISSUER, "export-a", keys),
                new CommerceIdentitySource.Binding(second.tenantId(), Kind.SERVICE, GUEST_ISSUER, "export-b", keys),
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.SERVICE, GUEST_ISSUER, "export-alt", keys),
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.SERVICE, GUEST_ISSUER, "export-download-a", keys),
                new CommerceIdentitySource.Binding(second.tenantId(), Kind.SERVICE, GUEST_ISSUER, "export-download-b", keys),
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.CUSTOMER, GUEST_ISSUER, "export-customer", keys)));
        var revoked = new AtomicBoolean(false);
        var identity = new CommerceIdentitySource() {
            @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(identitySnapshot); }
            @Override public TokenStatus status(Binding binding, String authorization, String subject) {
                return revoked.get() ? TokenStatus.REVOKED : TokenStatus.ACTIVE;
            }
        };
        var failClose = new AtomicBoolean(true);
        var failedDownload = new AtomicReference<String>();
        var readCalls = new AtomicInteger();
        var closedReads = new AtomicInteger();
        var afterSeal = new AtomicReference<Runnable>();
        var loseCommitAcknowledgement = new ThreadLocal<Boolean>();
        var artifacts = new OrderExportArtifacts() {
            @Override
            public Writer create(UUID attempt) throws IOException {
                var writer = Files.newBufferedWriter(spool.resolve(attempt.toString()), StandardOpenOption.CREATE_NEW);
                boolean fail = failClose.getAndSet(false);
                Runnable hook = afterSeal.getAndSet(null);
                return new FilterWriter(writer) {
                    @Override public void close() throws IOException {
                        super.close();
                        if (fail) {
                            throw new IOException("Fixture sealing failed");
                        }
                        if (hook != null) {
                            hook.run();
                        }
                    }
                };
            }

            @Override public Download open(UUID attempt) throws IOException {
                readCalls.incrementAndGet();
                var file = spool.resolve(attempt.toString());
                String failure = failedDownload.get();
                if ("missing".equals(failure)) {
                    throw new IOException("Fixture object unavailable");
                }
                long size = "midstream".equals(failure) ? 65536 : Files.size(file);
                if ("short".equals(failure)) {
                    size += 5;
                } else if ("long".equals(failure)) {
                    size -= 5;
                }
                InputStream contents = "midstream".equals(failure) ? new java.io.ByteArrayInputStream(new byte[32768])
                        : Files.newInputStream(file);
                return new Download(size, new java.io.FilterInputStream(contents) {
                    @Override public void close() throws IOException {
                        super.close();
                        closedReads.incrementAndGet();
                    }
                });
            }
            @Override public void discard(UUID attempt) throws IOException {
                Files.deleteIfExists(spool.resolve(attempt.toString()));
            }
        };
        String sharedNumber = "DURABLE-EXPORT-SHARED";
        var filter = new OrderReportFilter(sharedNumber, "DRAFT", null, null, null);
        var metadataSettings = new ArrayList<>(List.of("--ce.order-export.metadata.enabled=true", "--ce.order-export.download.enabled=true"));
        metadataSettings.addAll(exportGrant("metadata", 0, first, "export-a", "service-a"));
        metadataSettings.addAll(exportGrant("metadata", 1, second, "export-b", "service-b"));
        metadataSettings.addAll(exportGrant("download", 0, first, "export-download-a", "download-a"));
        metadataSettings.addAll(exportGrant("download", 1, second, "export-download-b", "download-b"));
        String firstBearer = signedIdentity(signingKey, "export-a", "service-a");
        String secondBearer = signedIdentity(signingKey, "export-b", "service-b");
        String downloadBearerA = signedIdentity(signingKey, "export-download-a", "download-a");
        String downloadBearerB = signedIdentity(signingKey, "export-download-b", "download-b");
        try (var api = start("commerce-api", () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(first, second, otherMaison))),
                identity, artifacts, null, metadataSettings.toArray(String[]::new))) {
            var verifier = api.getBean(CommerceIdentityVerifier.class);
            var serviceA = verifier.authenticate(firstBearer, first.tenantId(), Kind.SERVICE);
            var serviceB = verifier.authenticate(secondBearer, second.tenantId(), Kind.SERVICE);
            var orders = api.getBean(CommerceOwnershipOperations.class);
            var jobs = api.getBean(CommerceOrderExportJobs.class);
            var jdbc = api.getBean(JdbcTemplate.class);
            var submitted = new ArrayList<Long>();
            try {
                orders.saveNewOrderForService(serviceA, first, draftOrder(sharedNumber));
                var draftB = draftOrder(sharedNumber);
                draftB.setTotalAmount(new BigDecimal("98.76"));
                orders.saveNewOrderForService(serviceB, second, draftB);
                jdbc.execute("ALTER TABLE order_csv_export_scope ADD CONSTRAINT fixture_reject_export_scope CHECK (job_id < 0)");
                try {
                    assertThatThrownBy(() -> jobs.submit(serviceA, first, filter))
                            .hasRootCauseInstanceOf(SQLException.class)
                            .hasStackTraceContaining("fixture_reject_export_scope");
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `import-exports`", Integer.class)).isZero();
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_csv_export_scope", Integer.class)).isZero();
                } finally {
                    jdbc.execute("ALTER TABLE order_csv_export_scope DROP CHECK fixture_reject_export_scope");
                }
                long jobA = jobs.submit(serviceA, first, filter);
                submitted.add(jobA);
                long jobB = jobs.submit(serviceB, second, filter);
                submitted.add(jobB);
                assertThat(jobs.status(serviceA, first, jobA).state()).isEqualTo("PENDING");
                assertThatThrownBy(() -> jobs.download(serviceA, first, jobA, new ByteArrayOutputStream()))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
                int port = ((ServletWebServerApplicationContext) api).getWebServer().getPort();
                String downloadA = exportMetadataPath("/" + jobA + "/download", first);
                assertThat(get(port, downloadA, downloadBearerA).statusCode()).isEqualTo(409);
                assertThat(readCalls.get()).isZero();

                try (var worker = start("commerce-worker", null, null, artifacts)) {
                    assertThat(worker.getBeansOfType(CommerceOrderExportJobs.class)).isEmpty();
                    assertThatThrownBy(() -> worker.getBean(CommerceOrderExportWorker.class).processOne())
                            .isInstanceOf(IOException.class).hasMessage("Fixture sealing failed");
                }
                assertThat(jobs.status(serviceA, first, jobA).rowCount()).isNull();
                try (var files = Files.list(spool)) {
                    assertThat(files).isEmpty();
                }

                try (var restarted = start("commerce-worker", null, null, artifacts, loseCommitAcknowledgement)) {
                    var worker = restarted.getBean(CommerceOrderExportWorker.class);
                    assertThat(worker.processOne()).isTrue();
                    assertThat(jobs.status(serviceB, second, jobB).state()).isEqualTo("COMPLETED");
                    assertThat(worker.processOne()).isFalse();
                    jdbc.update("UPDATE order_csv_export_scope SET lease_until=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(3)) WHERE job_id=?", jobA);
                    assertThat(worker.processOne()).isTrue();
                    assertThat(worker.processOne()).isFalse();
                    var columns = java.util.List.of(OrderReportFilter.Column.TOTAL_AMOUNT, OrderReportFilter.Column.ORDER_NUMBER);
                    long fenced = jobs.submit(serviceA, first, new OrderReportFilter(sharedNumber, "DRAFT", null, null, null, columns));
                    submitted.add(fenced);
                    assertThat(jdbc.queryForObject("SELECT status FROM `import-exports` WHERE id=?", String.class, fenced))
                            .isEqualTo("CSV_PENDING_V2");
                    assertThat(jobs.status(serviceA, first, fenced).state()).isEqualTo("PENDING");
                    verifyExpiredExportCannotReplaceCompletedArtifact(worker, jdbc, afterSeal, fenced);
                    assertThat(jobs.status(serviceA, first, fenced).state()).isEqualTo("COMPLETED");
                    var selected = new ByteArrayOutputStream();
                    jobs.download(serviceA, first, fenced, selected);
                    assertThat(selected.toString(StandardCharsets.UTF_8))
                            .isEqualTo("totalAmount,orderNumber\r\n12.34,\"" + sharedNumber + "\"\r\n");
                    long recoveredCommit = jobs.submit(serviceA, first, filter);
                    submitted.add(recoveredCommit);
                    afterSeal.set(() -> loseCommitAcknowledgement.set(true));
                    assertThatThrownBy(worker::processOne).isInstanceOf(TransactionSystemException.class)
                            .hasMessage("Fixture commit acknowledgement lost");
                    assertThat(jobs.status(serviceA, first, recoveredCommit).state()).isEqualTo("COMPLETED");
                    var recovered = new ByteArrayOutputStream();
                    jobs.download(serviceA, first, recoveredCommit, recovered);
                    assertThat(recovered.toString(StandardCharsets.UTF_8)).contains(sharedNumber, ",12.34,");
                    try (var files = Files.list(spool)) {
                        assertThat(files).hasSize(4);
                    }
                }
                assertThat(jobs.status(serviceA, first, jobA).rowCount()).isEqualTo(1);
                assertThat(jobs.status(serviceB, second, jobB).rowCount()).isEqualTo(1);
                long jobOtherMaison = jobs.submit(serviceA, otherMaison, filter);
                submitted.add(jobOtherMaison);
                var firstPage = jobs.list(serviceA, first, 0, 2);
                assertThat(firstPage.getTotalElements()).isEqualTo(3);
                assertThat(firstPage.hasNext()).isTrue();
                assertThat(firstPage.getContent()).extracting(CommerceOrderExportJobs.Status::state)
                        .containsExactly("COMPLETED", "COMPLETED");
                assertThat(jobs.list(serviceA, first, 1, 2).getContent())
                        .extracting(CommerceOrderExportJobs.Status::id).containsExactly(jobA);
                assertThat(jobs.list(serviceA, first, 2, 2).getContent()).isEmpty();
                assertThat(jobs.list(serviceA, otherMaison, 0, 20).getContent())
                        .containsExactly(new CommerceOrderExportJobs.Status(jobOtherMaison, "PENDING", null,
                                jdbc.queryForObject("SELECT job_no FROM `import-exports` WHERE id=?", String.class, jobOtherMaison), false));
                assertThat(jobs.list(serviceB, second, 0, 20).getContent())
                        .containsExactly(new CommerceOrderExportJobs.Status(jobB, "COMPLETED", 1,
                                jdbc.queryForObject("SELECT job_no FROM `import-exports` WHERE id=?", String.class, jobB), true));
                assertThatThrownBy(() -> jobs.list(serviceB, first, 0, 20))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> jobs.list(serviceA, first, 0, 201))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
                String firstList = exportMetadataPath("", first);
                var http = get(port, firstList + "&page=1&size=2", firstBearer);
                var mapper = api.getBean(com.fasterxml.jackson.databind.ObjectMapper.class);
                assertThat(http.statusCode()).isEqualTo(200);
                assertThat(http.headers().firstValue("Cache-Control")).contains("no-store");
                var page = mapper.readTree(http.body());
                assertThat(page.path("total").asInt()).isEqualTo(3);
                assertThat(page.path("data").size()).isEqualTo(1);
                assertThat(page.path("data").get(0).path("id").asLong()).isEqualTo(jobA);
                assertThat(http.body()).doesNotContain("artifact", "fileUrl", sharedNumber);
                String firstJob = exportMetadataPath("/" + jobA, first);
                assertThat(get(port, firstJob, firstBearer).statusCode()).isEqualTo(200);
                assertThat(get(port, exportMetadataPath("/" + jobA, second), secondBearer).statusCode()).isEqualTo(404);
                assertThat(get(port, firstJob, secondBearer).statusCode()).isEqualTo(401);
                assertThat(get(port, firstList).statusCode()).isEqualTo(401);
                assertThat(get(port, exportMetadataPath("", otherMaison), firstBearer).statusCode()).isEqualTo(403);
                assertThat(get(port, firstList, signedIdentity(signingKey, "export-alt", "service-a")).statusCode()).isEqualTo(403);
                assertThat(get(port, firstList, signedIdentity(signingKey, "export-a", "other-service")).statusCode()).isEqualTo(403);
                assertThat(get(port, firstList, signedIdentity(signingKey, "export-customer", "service-a")).statusCode()).isEqualTo(401);
                assertThat(get(port, firstList + "&size=201", firstBearer).statusCode()).isEqualTo(400);
                assertThat(get(port, firstList.replace("&seller=shared-seller", ""), firstBearer).statusCode()).isEqualTo(400);
                revoked.set(true);
                assertThat(get(port, firstList, firstBearer).statusCode()).isEqualTo(401);
                revoked.set(false);
                var csvA = new ByteArrayOutputStream();
                var csvB = new ByteArrayOutputStream();
                jobs.download(serviceA, first, jobA, csvA);
                jobs.download(serviceB, second, jobB, csvB);
                assertThat(csvA.toString(StandardCharsets.UTF_8)).contains(sharedNumber, ",12.34,").doesNotContain(",98.76,");
                assertThat(csvB.toString(StandardCharsets.UTF_8)).contains(sharedNumber, ",98.76,").doesNotContain(",12.34,");
                var unauthorized = new ByteArrayOutputStream();
                assertThatThrownBy(() -> jobs.download(serviceB, second, jobA, unauthorized))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                assertThat(unauthorized.size()).isZero();
                int beforeHttp = readCalls.get();
                assertThat(get(port, downloadA, firstBearer).statusCode()).isEqualTo(403);
                assertThat(get(port, exportMetadataPath("/" + jobA + "/download", second), downloadBearerB).statusCode()).isEqualTo(404);
                assertThat(get(port, exportMetadataPath("/" + jobA + "/download", otherMaison), downloadBearerA).statusCode()).isEqualTo(403);
                assertThat(readCalls.get()).isEqualTo(beforeHttp);
                var download = get(port, downloadA, downloadBearerA);
                assertThat(download.statusCode()).isEqualTo(200);
                assertThat(download.body()).isEqualTo(csvA.toString(StandardCharsets.UTF_8));
                assertThat(download.headers().firstValueAsLong("Content-Length")).hasValue(csvA.size());
                assertThat(download.headers().firstValue("Cache-Control")).contains("no-store");
                assertThat(download.headers().firstValue("X-CE-Order-Export-Download")).contains("v1");
                var head = request(port, downloadA, downloadBearerA, "HEAD");
                assertThat(head.statusCode()).isEqualTo(200);
                assertThat(head.body()).isEmpty();
                assertThat(head.headers().firstValueAsLong("Content-Length")).hasValue(csvA.size());
                for (String fault : List.of("missing", "short", "long")) {
                    failedDownload.set(fault);
                    var response = get(port, downloadA, downloadBearerA);
                    assertThat(response.statusCode()).as(fault).isEqualTo(503);
                    assertThat(response.body()).isEmpty();
                    assertThat(response.headers().firstValue("Content-Disposition")).isEmpty();
                }
                failedDownload.set("midstream");
                assertThatThrownBy(() -> get(port, downloadA, downloadBearerA)).isInstanceOf(IOException.class);
                assertThat(closedReads.get()).isEqualTo(readCalls.get() - 1);
                failedDownload.set(null);
                assertThat(get(port, downloadA, downloadBearerA).body()).isEqualTo(csvA.toString(StandardCharsets.UTF_8));
            } finally {
                for (long id : submitted) {
                    jdbc.update("DELETE FROM order_csv_export_scope WHERE job_id=?", id);
                    jdbc.update("DELETE FROM `import-exports` WHERE id=?", id);
                }
                jdbc.update("DELETE FROM order_ownership WHERE order_no=?", sharedNumber);
                jdbc.update("DELETE FROM orders WHERE order_no=?", sharedNumber);
            }
        }
        try (var api = start("commerce-api", null, identity, null, null, "--ce.order-export.metadata.enabled=true")) {
            int port = ((ServletWebServerApplicationContext) api).getWebServer().getPort();
            assertThat(get(port, exportMetadataPath("", first), firstBearer).statusCode()).isEqualTo(503);
            assertThat(get(port, exportMetadataPath("/1/download", first), downloadBearerA).statusCode()).isEqualTo(404);
            assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(200);
        }
    }

    private void verifyExpiredExportCannotReplaceCompletedArtifact(CommerceOrderExportWorker worker, JdbcTemplate jdbc,
            AtomicReference<Runnable> afterSeal, long id) throws Exception {
        var sealed = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        afterSeal.set(() -> {
            sealed.countDown();
            try {
                assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        });
        var old = CompletableFuture.supplyAsync(() -> {
            try {
                return worker.processOne();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        try {
            assertThat(sealed.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT status FROM `import-exports` WHERE id=?", String.class, id))
                    .isEqualTo("CSV_RUNNING_V2");
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM order_csv_export_scope scope
                    JOIN `import-exports` job ON job.id=scope.job_id
                    WHERE job.id=? AND scope.artifact_token IS NULL AND job.status IN ('PENDING','RUNNING')
                    """, Integer.class, id)).isZero();
            jdbc.update("UPDATE order_csv_export_scope SET lease_until=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(3)) WHERE job_id=?", id);
            assertThat(worker.processOne()).isTrue();
        } finally {
            resume.countDown();
            assertThat(old.get(10, TimeUnit.SECONDS)).isFalse();
        }
    }

    @Test
    void exportAdmissionReplaysOneCommittedJobUnderContentionAndLostResponse() throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("command-receipt-fixture").generate();
        var keys = new JWKSet(key.toPublicJWK());
        var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                new CommerceIdentitySource.Binding(SELLING_SCOPE.tenantId(), Kind.SERVICE, GUEST_ISSUER, "command-a", keys),
                new CommerceIdentitySource.Binding(OTHER_TENANT_SCOPE.tenantId(), Kind.SERVICE, GUEST_ISSUER, "command-b", keys)));
        var identity = new CommerceIdentitySource() {
            @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(snapshot); }
            @Override public TokenStatus status(Binding binding, String authorization, String subject) { return TokenStatus.ACTIVE; }
        };
        var storage = new OrderExportArtifacts() {
            @Override public Writer create(UUID attempt) { throw new AssertionError("Admission must not write a file"); }
            @Override public Download open(UUID attempt) { throw new AssertionError("Admission must not read a file"); }
            @Override public void discard(UUID attempt) { throw new AssertionError("Admission must not remove a file"); }
        };
        var loseCommitAcknowledgement = new ThreadLocal<Boolean>();
        String requestKey = "01890abc-1234-7000-8000-000000000001";
        String lostResponseKey = "01890abc-1234-7000-8000-000000000002";
        String failedWriteKey = "01890abc-1234-7000-8000-000000000003";
        var filter = new OrderReportFilter("command-receipt-fixture", "DRAFT", null, null, null);
        try (var api = start("commerce-api", null, identity, storage, loseCommitAcknowledgement)) {
            var verifier = api.getBean(CommerceIdentityVerifier.class);
            var a = verifier.authenticate(signedIdentity(key, "command-a", "service"), SELLING_SCOPE.tenantId(), Kind.SERVICE);
            var b = verifier.authenticate(signedIdentity(key, "command-b", "service"), OTHER_TENANT_SCOPE.tenantId(), Kind.SERVICE);
            var otherActor = verifier.authenticate(signedIdentity(key, "command-a", "other-service"), SELLING_SCOPE.tenantId(), Kind.SERVICE);
            var jobs = api.getBean(CommerceOrderExportJobs.class);
            var jdbc = api.getBean(JdbcTemplate.class);
            try {
                jdbc.execute("ALTER TABLE order_csv_export_scope ADD CONSTRAINT fixture_reject_command_scope CHECK (job_id < 0)");
                try {
                    assertThatThrownBy(() -> jobs.submitIdempotently(a, SELLING_SCOPE, filter, failedWriteKey))
                            .hasStackTraceContaining("fixture_reject_command_scope");
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isZero();
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `import-exports`", Integer.class)).isZero();
                } finally {
                    jdbc.execute("ALTER TABLE order_csv_export_scope DROP CHECK fixture_reject_command_scope");
                }

                var workers = Executors.newFixedThreadPool(100);
                var ready = new CountDownLatch(100);
                var run = new CountDownLatch(1);
                var attempts = new ArrayList<java.util.concurrent.Future<Long>>();
                long committed;
                try {
                    for (int i = 0; i < 100; i++) {
                        attempts.add(workers.submit(() -> {
                            ready.countDown();
                            if (!run.await(15, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Fixture did not release simultaneous requests");
                            }
                            return jobs.submitIdempotently(a, SELLING_SCOPE, filter, requestKey);
                        }));
                    }
                    assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
                    run.countDown();
                    committed = attempts.get(0).get(35, TimeUnit.SECONDS);
                    for (var attempt : attempts) {
                        assertThat(attempt.get(35, TimeUnit.SECONDS)).isEqualTo(committed);
                    }
                } finally {
                    run.countDown();
                    workers.shutdownNow();
                    assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
                }
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `import-exports`", Integer.class)).isEqualTo(1);
                assertThat(jobs.submitIdempotently(a, SELLING_SCOPE, filter, requestKey.toUpperCase(java.util.Locale.ROOT)))
                        .isEqualTo(committed);
                assertThatThrownBy(() -> jobs.submitIdempotently(a, SELLING_SCOPE,
                        new OrderReportFilter(filter.orderNumber(), "COMPLETED", null, null, null), requestKey))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
                assertThat(jobs.submitIdempotently(b, OTHER_TENANT_SCOPE, filter, requestKey)).isNotEqualTo(committed);
                assertThat(jobs.submitIdempotently(otherActor, SELLING_SCOPE, filter, requestKey)).isNotEqualTo(committed);
                assertThat(jobs.submitIdempotently(a, SELLING_SCOPE, filter, failedWriteKey)).isNotEqualTo(committed);
                assertThatThrownBy(() -> jobs.submitIdempotently(a, SELLING_SCOPE, filter, "legacy-key"))
                        .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));

                loseCommitAcknowledgement.set(true);
                assertThatThrownBy(() -> jobs.submitIdempotently(a, SELLING_SCOPE, filter, lostResponseKey))
                        .isInstanceOf(TransactionSystemException.class).hasMessage("Fixture commit acknowledgement lost");
                long recorded = jdbc.queryForObject("SELECT MAX(id) FROM `import-exports`", Long.class);
                try (var restarted = start("commerce-api", null, identity)) {
                    assertThat(restarted.getBean(CommerceOrderExportJobs.class)
                            .submitIdempotently(a, SELLING_SCOPE, filter, lostResponseKey)).isEqualTo(recorded);
                }
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isEqualTo(5);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `import-exports`", Integer.class)).isEqualTo(5);
                assertThat(jdbc.update("UPDATE scoped_command_receipt SET result_id=NULL WHERE result_id=?", committed)).isEqualTo(1);
                assertThatThrownBy(() -> jobs.submitIdempotently(a, SELLING_SCOPE, filter, requestKey))
                        .isInstanceOfSatisfying(DcException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(error.isRetryable()).isTrue();
                        });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `import-exports`", Integer.class)).isEqualTo(5);
            } finally {
                loseCommitAcknowledgement.remove();
                jdbc.update("DELETE FROM scoped_command_receipt");
                jdbc.update("DELETE FROM order_csv_export_scope");
                jdbc.update("DELETE FROM `import-exports`");
            }
        }
    }

    @Test
    void sagaLookupsAndStepsRequirePersistedSellingScope() throws Exception {
        var first = SELLING_SCOPE;
        var second = OTHER_TENANT_SCOPE;
        var anotherMaison = new TransactionScope(first.tenantId(), new MaisonId("unassigned-maison"),
                first.marketId(), first.sellingLegalEntityId());
        var assignments = new AtomicReference<>(Optional.of(
                new SellingScopeAssignments.Snapshot(Set.of(first, second))));
        var signingKey = new RSAKeyGenerator(2048).keyID("saga-fixture").generate();
        var keys = new JWKSet(signingKey.toPublicJWK());
        var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                new CommerceIdentitySource.Binding(first.tenantId(), Kind.SERVICE, GUEST_ISSUER, "saga-a", keys),
                new CommerceIdentitySource.Binding(second.tenantId(), Kind.SERVICE, GUEST_ISSUER, "saga-b", keys)));
        var source = new CommerceIdentitySource() {
            @Override
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(snapshot);
            }

            @Override
            public TokenStatus status(Binding binding, String authorization, String subject) {
                return TokenStatus.ACTIVE;
            }
        };
        try (var api = start("commerce-api", assignments::get, source)) {
            var verifier = api.getBean(CommerceIdentityVerifier.class);
            var serviceA = verifier.authenticate(signedIdentity(signingKey, "saga-a", "service-a"), first.tenantId(), Kind.SERVICE);
            var serviceB = verifier.authenticate(signedIdentity(signingKey, "saga-b", "service-b"), second.tenantId(), Kind.SERVICE);
            var operations = api.getBean(CommerceSagaOwnershipOperations.class);
            var jdbc = api.getBean(JdbcTemplate.class);
            try {
                long orderId = 88310L;
                jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) VALUES (?,'P006-SAGA-ORDER','WEB','DRAFT',12.00,'CNY')", orderId);
                jdbc.update("""
                        INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                        VALUES (?,'P006-SAGA-ORDER',?,?,?,?,0)
                        """, orderId, first.tenantId().value(), first.maisonId().value(), first.marketId().value(), first.sellingLegalEntityId().value());
                var firstSaga = operations.saveNewOrderInstance(serviceA, first, orderId, newSaga("P006-SAGA-A"));
                var secondSaga = operations.saveNewInstance(serviceB, second, newSaga("P006-SAGA-B"));
                assertThat(jdbc.queryForObject("SELECT order_id FROM order_saga_link WHERE saga_instance_id=?", Long.class,
                        firstSaga.getId())).isEqualTo(orderId);
                assertThatThrownBy(() -> operations.saveNewOrderInstance(serviceB, second, orderId, newSaga("P006-SAGA-FOREIGN")))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                var tx = new TransactionTemplate(api.getBean(PlatformTransactionManager.class));
                tx.executeWithoutResult(status -> {
                    var candidate = operations.saveNewOrderInstance(serviceA, first, orderId, newSaga("P006-SAGA-ROLLBACK"));
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_saga_link WHERE saga_instance_id=?", Integer.class,
                            candidate.getId())).isOne();
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_saga_link WHERE order_id=?", Integer.class, orderId)).isOne();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM saga_instances WHERE saga_key IN ('P006-SAGA-ROLLBACK','P006-SAGA-FOREIGN')", Integer.class)).isZero();
                jdbc.update("INSERT INTO saga_instances(saga_key,saga_type,status,payload) VALUES (?,?,?,?)",
                        "P006-SAGA-LEGACY", "TEST", "PENDING", "{\"tenant\":\"tenant-a\"}");
                long unownedId = jdbc.queryForObject(
                        "SELECT id FROM saga_instances WHERE saga_key='P006-SAGA-LEGACY'", Long.class);
                jdbc.update("INSERT INTO saga_steps(saga_instance_id,step_index,step_name) VALUES (?,?,?),(?,?,?)",
                        firstSaga.getId(), 0, "first-only", secondSaga.getId(), 0, "second-only");
                var page = PageRequest.of(0, 1, Sort.by("id"));

                assertThat(operations.findInstance(serviceA, first, firstSaga.getId()).getSagaKey()).isEqualTo("P006-SAGA-A");
                assertThat(operations.findSteps(serviceB, second, secondSaga.getId()))
                        .extracting(SagaStep::getStepName).containsExactly("second-only");
                var firstPage = operations.pageInstances(serviceA, first, page);
                assertThat(firstPage.getTotalElements()).isEqualTo(1);
                assertThat(firstPage.getContent()).extracting(SagaInstance::getId).containsExactly(firstSaga.getId());
                assertThat(operations.pageInstances(serviceA, anotherMaison, page)).isEmpty();
                assertThatThrownBy(() -> operations.findSteps(serviceA, first, secondSaga.getId()))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                assertThatThrownBy(() -> operations.findInstance(serviceA, first, unownedId))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                assertThatThrownBy(() -> operations.pageInstances(serviceA, second, page))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> operations.saveNewInstance(serviceA, first, secondSaga))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
                assertThatThrownBy(() -> operations.saveNewInstance(serviceA, anotherMaison, newSaga("P006-SAGA-DENIED")))
                        .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM saga_instances WHERE saga_key='P006-SAGA-DENIED'",
                        Integer.class)).isZero();

                assignments.set(Optional.empty());
                assertThat(operations.findSteps(serviceA, first, firstSaga.getId()))
                        .extracting(SagaStep::getStepName).containsExactly("first-only");
                assertThatThrownBy(() -> operations.saveNewInstance(serviceA, first, newSaga("P006-SAGA-DENIED")))
                        .isInstanceOfSatisfying(DcException.class, e -> {
                            assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(e.isRetryable()).isTrue();
                        });
            } finally {
                String fixtureIds = "SELECT id FROM saga_instances WHERE saga_key LIKE 'P006-SAGA-%'";
                jdbc.update("DELETE FROM order_saga_link WHERE saga_instance_id IN (" + fixtureIds + ")");
                jdbc.update("DELETE FROM saga_steps WHERE saga_instance_id IN (" + fixtureIds + ")");
                jdbc.update("DELETE FROM saga_instance_ownership WHERE saga_instance_id IN (" + fixtureIds + ")");
                jdbc.update("DELETE FROM saga_instances WHERE saga_key LIKE 'P006-SAGA-%'");
                jdbc.update("DELETE FROM order_ownership WHERE order_id=88310");
                jdbc.update("DELETE FROM orders WHERE id=88310");
            }
        }
    }

    private static SagaInstance newSaga(String sagaKey) {
        var instance = new SagaInstance();
        instance.setSagaType("TEST");
        instance.setSagaKey(sagaKey);
        instance.setStatus(SagaStatus.PENDING.name());
        return instance;
    }

    private static Cart newCart(String number) {
        var cart = new Cart();
        cart.setCartNo(number);
        return cart;
    }

    @Test
    void revokedAssignmentRejectsNewTransactionsWithoutChangingCommittedOwnership() {
        var assignments = new AtomicReference<>(Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SELLING_SCOPE))));
        try (var api = start("commerce-api", assignments::get)) {
            var operations = api.getBean(CommerceOwnershipOperations.class);
            var jdbc = api.getBean(JdbcTemplate.class);
            var saved = operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, draftOrder("PREVIOUS-ASSIGNMENT"));
            try {
                // The service transaction has committed before the approved source changes.
                var before = jdbc.queryForMap("SELECT * FROM order_ownership WHERE order_id=?", saved.getId());
                var orderBefore = jdbc.queryForMap("SELECT * FROM orders WHERE id=?", saved.getId());
                assignments.set(Optional.empty());
                assertThatThrownBy(() -> operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE,
                        draftOrder("NO-ACTIVE-ASSIGNMENT")))
                        .isInstanceOfSatisfying(DcException.class, error -> {
                            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                            assertThat(error.isRetryable()).isTrue();
                        });
                assertThat(api.getBean(OrderRepository.class).findByOrderNo("NO-ACTIVE-ASSIGNMENT")).isEmpty();
                var ownership = api.getBean(OrderOwnershipRepository.class);
                assertThat(ownership.findOwnedOrder(saved.getId(), SELLING_SCOPE)).isPresent();
                assertThat(ownership.findOwnedOrder(saved.getId(), OTHER_TENANT_SCOPE)).isEmpty();
                assertThat(jdbc.queryForMap("SELECT * FROM order_ownership WHERE order_id=?", saved.getId())).isEqualTo(before);
                assertThat(jdbc.queryForMap("SELECT * FROM orders WHERE id=?", saved.getId())).isEqualTo(orderBefore);
            } finally {
                jdbc.update("DELETE FROM order_ownership WHERE order_id=?", saved.getId());
                jdbc.update("DELETE FROM orders WHERE id=?", saved.getId());
            }
        }
    }

    @Test
    void approvedOperationsCannotAttributeUnownedLegacyOrdersCartsOrStockHolds() {
        try (var api = start("commerce-api",
                () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SELLING_SCOPE))))) {
            var jdbc = api.getBean(JdbcTemplate.class);
            var operations = api.getBean(CommerceOwnershipOperations.class);
            try {
                jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) "
                        + "VALUES(99511,'UNOWNED-LEGACY-ORDER','WEB','CONFIRMED',41.90,'CNY')");
                jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,line_total,currency,stock_hold_id) "
                        + "VALUES(99512,99511,1,'LEGACY-SKU',1,41.90,'CNY','LEGACY-ORDER-HOLD')");
                jdbc.update("INSERT INTO carts(id,cart_no,total_amount) VALUES(99513,'UNOWNED-LEGACY-CART','41.90')");
                jdbc.update("INSERT INTO cart_items(id,cart_id,line_id,stock_hold_id,unit_price_amount) "
                        + "VALUES(99514,99513,'LEGACY-LINE','LEGACY-CART-HOLD','41.90')");
                var orderBefore = jdbc.queryForMap("SELECT * FROM orders WHERE id=99511");
                var orderLineBefore = jdbc.queryForMap("SELECT * FROM order_items WHERE id=99512");
                var cartBefore = jdbc.queryForMap("SELECT * FROM carts WHERE id=99513");
                var cartLineBefore = jdbc.queryForMap("SELECT * FROM cart_items WHERE id=99514");
                var legacyOrder = api.getBean(OrderRepository.class).findById(99511L).orElseThrow();
                var legacyCart = api.getBean(CartRepository.class).findById(99513L).orElseThrow();

                assertThatThrownBy(() -> operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, legacyOrder))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> operations.saveNewCart(SELLING_SCOPE.tenantId(), SELLING_SCOPE, legacyCart))
                        .isInstanceOf(IllegalArgumentException.class);
                var transaction = new TransactionTemplate(api.getBean(PlatformTransactionManager.class));
                assertThatThrownBy(() -> transaction.executeWithoutResult(status -> operations.pinOrderLineStock(
                        SELLING_SCOPE.tenantId(), SELLING_SCOPE, 99511L, 99512L,
                        new OrderLineStockReference("external-owner", "external-node", "external-reservation"))))
                        .isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));

                assertThat(jdbc.queryForMap("SELECT * FROM orders WHERE id=99511")).isEqualTo(orderBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM order_items WHERE id=99512")).isEqualTo(orderLineBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM carts WHERE id=99513")).isEqualTo(cartBefore);
                assertThat(jdbc.queryForMap("SELECT * FROM cart_items WHERE id=99514")).isEqualTo(cartLineBefore);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership WHERE order_id=99511", Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cart_ownership WHERE cart_id=99513", Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_line_stock_snapshot WHERE order_item_id=99512", Integer.class)).isZero();
                assertThat(api.getBean(OrderOwnershipRepository.class).findOwnedOrder(99511L, SELLING_SCOPE)).isEmpty();
                assertThat(api.getBean(CartOwnershipRepository.class).findOwnedCart(99513L, SELLING_SCOPE)).isEmpty();
                assertThat(api.getBean(OrderLineStockSnapshotRepository.class).findStockReference(99512L, SELLING_SCOPE)).isEmpty();
            } finally {
                jdbc.update("DELETE FROM order_line_stock_snapshot WHERE order_item_id=99512");
                jdbc.update("DELETE FROM order_ownership WHERE order_id=99511");
                jdbc.update("DELETE FROM cart_ownership WHERE cart_id=99513");
                jdbc.update("DELETE FROM cart_items WHERE id=99514");
                jdbc.update("DELETE FROM carts WHERE id=99513");
                jdbc.update("DELETE FROM order_items WHERE id=99512");
                jdbc.update("DELETE FROM orders WHERE id=99511");
            }
        }
    }

    private void verifyAuthorizedOwnershipOperations(ConfigurableApplicationContext context) {
        var operations = context.getBean(CommerceOwnershipOperations.class);
        var orderOwnership = context.getBean(OrderOwnershipRepository.class);
        var cartOwnership = context.getBean(CartOwnershipRepository.class);
        var order = draftOrder("AUTHORIZED-ORDER");
        var cart = new Cart();
        cart.setCartNo("AUTHORIZED-CART");
        var item = new CartItem();
        item.setCart(cart);
        item.setLineId("AUTHORIZED-ITEM");
        cart.getItems().add(item);
        operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, order);
        operations.saveNewCart(SELLING_SCOPE.tenantId(), SELLING_SCOPE, cart);
        assertThat(orderOwnership.findOwnedOrder(order.getId(), SELLING_SCOPE)).isPresent();
        assertThat(cartOwnership.findOwnedCart(cart.getId(), SELLING_SCOPE)).isPresent();
        assertThat(orderOwnership.findOwnedOrder(order.getId(), OTHER_TENANT_SCOPE)).isEmpty();
        assertThat(cartOwnership.findOwnedCart(cart.getId(), OTHER_TENANT_SCOPE)).isEmpty();

        var unassigned = new TransactionScope(SELLING_SCOPE.tenantId(), SELLING_SCOPE.maisonId(),
                SELLING_SCOPE.marketId(), new SellingLegalEntityId("unassigned-seller"));
        assertThatThrownBy(() -> operations.saveNewCart(SELLING_SCOPE.tenantId(), unassigned, new Cart()))
                .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> operations.saveNewOrder(OTHER_TENANT_SCOPE.tenantId(), SELLING_SCOPE, draftOrder("WRONG-TENANT")))
                .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, order))
                .isInstanceOf(IllegalArgumentException.class);
        verifyCartCreationRetainsOriginalItemOwnership(context, operations, cart, item);
        var reference = new OrderLineStockReference("source-owner", "source-node", "external-reservation");
        assertThatThrownBy(() -> operations.pinOrderLineStock(SELLING_SCOPE.tenantId(), SELLING_SCOPE,
                order.getId(), 9941L, reference)).isInstanceOf(IllegalTransactionStateException.class);

        var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        var jdbc = context.getBean(JdbcTemplate.class);
        var stockSnapshots = context.getBean(OrderLineStockSnapshotRepository.class);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> operations.pinOrderLineStock(
                OTHER_TENANT_SCOPE.tenantId(), OTHER_TENANT_SCOPE, order.getId(), 9941L, reference)))
                .isInstanceOfSatisfying(DcException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
        var rolledBackId = transaction.execute(status -> {
            var saved = operations.saveNewOrder(SELLING_SCOPE.tenantId(), SELLING_SCOPE, draftOrder("ROLL-BACK"));
            jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,currency) VALUES (9941,?,1,'ORDER-SKU',1,'CNY')",
                    saved.getId());
            operations.pinOrderLineStock(SELLING_SCOPE.tenantId(), SELLING_SCOPE, saved.getId(), 9941L, reference);
            assertThat(orderOwnership.findOwnedOrder(saved.getId(), SELLING_SCOPE)).isPresent();
            assertThat(stockSnapshots.findStockReference(9941L, SELLING_SCOPE)).contains(reference);
            status.setRollbackOnly();
            return saved.getId();
        });
        assertThat(context.getBean(OrderRepository.class).findByOrderNo("ROLL-BACK")).isEmpty();
        assertThat(orderOwnership.findOwnedOrder(rolledBackId, SELLING_SCOPE)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE id=9941", Integer.class)).isZero();
        assertThat(stockSnapshots.findStockReference(9941L, SELLING_SCOPE)).isEmpty();
    }

    private void verifyCartCreationRetainsOriginalItemOwnership(ConfigurableApplicationContext context,
            CommerceOwnershipOperations operations, Cart original, CartItem originalItem) {
        var versioned = new Cart();
        versioned.setCartNo("VERSIONED-NEW-CART");
        versioned.setVersion(0L);
        assertThatThrownBy(() -> operations.saveNewCart(OTHER_TENANT_SCOPE.tenantId(), OTHER_TENANT_SCOPE, versioned))
                .isInstanceOf(IllegalArgumentException.class);

        var attachedExisting = new Cart();
        attachedExisting.setCartNo("EXISTING-ITEM-CART");
        var existing = new CartItem();
        existing.setId(originalItem.getId());
        existing.setCart(attachedExisting);
        existing.setLineId("EXISTING-ITEM");
        attachedExisting.getItems().add(existing);
        assertThatThrownBy(() -> operations.saveNewCart(OTHER_TENANT_SCOPE.tenantId(), OTHER_TENANT_SCOPE, attachedExisting))
                .isInstanceOf(IllegalArgumentException.class);

        var wrongParent = new Cart();
        wrongParent.setCartNo("WRONG-OWNER-CART");
        var otherCartItem = new CartItem();
        otherCartItem.setCart(original);
        otherCartItem.setLineId("WRONG-OWNER-ITEM");
        wrongParent.getItems().add(otherCartItem);
        assertThatThrownBy(() -> operations.saveNewCart(OTHER_TENANT_SCOPE.tenantId(), OTHER_TENANT_SCOPE, wrongParent))
                .isInstanceOf(IllegalArgumentException.class);

        var jdbc = context.getBean(JdbcTemplate.class);
        jdbc.update("INSERT INTO carts(id,cart_no) VALUES (9931,'UNRESOLVED-ITEM-CART')");
        jdbc.update("INSERT INTO cart_items(id,cart_id,line_id) VALUES (9932,9931,'UNRESOLVED-ITEM')");
        var attachedLegacy = new Cart();
        attachedLegacy.setCartNo("LEGACY-ITEM-CART");
        var legacyItem = new CartItem();
        legacyItem.setId(9932L);
        legacyItem.setCart(attachedLegacy);
        legacyItem.setLineId("LEGACY-ITEM");
        attachedLegacy.getItems().add(legacyItem);
        assertThatThrownBy(() -> operations.saveNewCart(OTHER_TENANT_SCOPE.tenantId(), OTHER_TENANT_SCOPE, attachedLegacy))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(jdbc.queryForObject("SELECT cart_id FROM cart_items WHERE id=?", Long.class, originalItem.getId()))
                .isEqualTo(original.getId());
        assertThat(jdbc.queryForObject("SELECT cart_id FROM cart_items WHERE id=9932", Long.class)).isEqualTo(9931L);
        assertThat(context.getBean(CartOwnershipRepository.class).findOwnedCart(9931L, OTHER_TENANT_SCOPE)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM carts WHERE cart_no IN "
                + "('VERSIONED-NEW-CART','EXISTING-ITEM-CART','WRONG-OWNER-CART','LEGACY-ITEM-CART')", Integer.class)).isZero();
    }

    private Order draftOrder(String orderNo) {
        var order = new Order();
        order.setOrderNo(orderNo);
        order.setChannel("WEB");
        order.setStatus("DRAFT");
        order.setTotalAmount(new BigDecimal("12.34"));
        order.setCurrency("CNY");
        return order;
    }

    private void verifyOrderOwnership(ConfigurableApplicationContext context) {
        var orders = context.getBean(OrderOwnershipRepository.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        var scope = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison"),
                new MarketId("market"), new SellingLegalEntityId("shared-seller"));
        var otherTenant = new TransactionScope(new TenantId("tenant-b"), scope.maisonId(),
                scope.marketId(), scope.sellingLegalEntityId());
        var otherScopes = List.of(
                otherTenant,
                new TransactionScope(new TenantId("Tenant-a"), scope.maisonId(), scope.marketId(), scope.sellingLegalEntityId()),
                new TransactionScope(scope.tenantId(), new MaisonId("other-maison"), scope.marketId(), scope.sellingLegalEntityId()),
                new TransactionScope(scope.tenantId(), scope.maisonId(), new MarketId("other-market"), scope.sellingLegalEntityId()),
                new TransactionScope(scope.tenantId(), scope.maisonId(), scope.marketId(), new SellingLegalEntityId("other-seller")));
        var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency) "
                    + "VALUES (981,'SCOPED-981','WEB','CONFIRMED',12.34,'CNY'),"
                    + "(982,'UNRESOLVED-982','WEB','CONFIRMED',45.67,'CNY')");
            orders.save(new OrderOwnership(981L, "SCOPED-981", scope));
            assertThat(orders.findOwnedOrder(981L, scope)).isPresent();
            for (var otherScope : otherScopes) {
                assertThat(orders.findOwnedOrder(981L, otherScope)).as("query scope %s", otherScope).isEmpty();
            }
            assertThat(orders.findOwnedOrder(982L, scope)).isEmpty();
        });
        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
                orders.save(new OrderOwnership(981L, "SCOPED-981", otherTenant))))
                .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                .hasStackTraceContaining("Duplicate entry");
        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
                orders.save(new OrderOwnership(983L, "MISSING-983", scope))))
                .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                .hasStackTraceContaining("fk_order_ownership_order");
        assertThat(orders.findOwnedOrder(981L, scope)).isPresent();
        assertThat(orders.findOwnedOrder(981L, otherTenant)).isEmpty();
        verifyCartAndStockOwnership(context, scope, otherScopes, transaction);
    }

    private void verifyCartAndStockOwnership(ConfigurableApplicationContext context, TransactionScope scope,
            List<TransactionScope> otherScopes, TransactionTemplate transaction) {
        var carts = context.getBean(CartOwnershipRepository.class);
        var stock = context.getBean(OrderLineStockSnapshotRepository.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        var reserved = new OrderLineStockReference("external-owner", "external-node", "external-reservation");
        var unreserved = new OrderLineStockReference("external-owner", "external-node", null);
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("INSERT INTO carts(id,cart_no) VALUES (971,'SCOPED-CART'),(972,'UNRESOLVED-CART')");
            jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,currency,stock_hold_id) VALUES "
                    + "(984,981,1,'FIRST-SKU',1,'CNY',NULL),(985,981,2,'SECOND-SKU',1,'CNY',NULL),"
                    + "(986,982,1,'LEGACY-SKU',1,'CNY','LEGACY-HOLD')");
            carts.save(new CartOwnership(971L, "SCOPED-CART", scope));
            stock.save(new OrderLineStockSnapshot(984L, 981L, reserved));
            stock.save(new OrderLineStockSnapshot(985L, 981L, unreserved));

            assertThat(carts.findOwnedCart(971L, scope)).isPresent();
            assertThat(carts.findOwnedCart(972L, scope)).isEmpty();
            assertThat(stock.findStockReference(984L, scope)).contains(reserved);
            assertThat(stock.findStockReference(985L, scope)).contains(unreserved);
            assertThat(stock.findStockReference(986L, scope)).isEmpty();
            for (var otherScope : otherScopes) {
                assertThat(carts.findOwnedCart(971L, otherScope)).isEmpty();
                assertThat(stock.findStockReference(984L, otherScope)).isEmpty();
            }
            assertThatThrownBy(() -> jdbc.update("INSERT INTO order_line_stock_snapshot VALUES "
                    + "(986,981,'other-owner','other-node','other-reference',0)"))
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                    .hasStackTraceContaining("fk_order_stock_line");
            assertThatThrownBy(() -> jdbc.update("INSERT INTO order_line_stock_snapshot VALUES "
                    + "(986,982,'other-owner','other-node','other-reference',0)"))
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                    .hasStackTraceContaining("fk_order_stock_ownership");
            assertThatThrownBy(() -> jdbc.update("UPDATE order_items SET order_id=982 WHERE id=984"))
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                    .hasStackTraceContaining("fk_order_stock_line");
            assertThat(stock.findStockReference(984L, scope)).contains(reserved);
        });
    }

    private void verifyCommercePersistenceAndBroker(ConfigurableApplicationContext context) {
        assertThat(context.getBean(OrderRepository.class).count()).isZero();
        assertThat(context.getBean(StoreRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        assertThat(context.getBean(EntityManagerFactory.class).getMetamodel().getEntities())
                .allSatisfy(entity -> assertThat(entity.getJavaType().getPackageName())
                        .doesNotStartWith("com.deepcommerce.payment")
                        .doesNotStartWith("com.deepcommerce.adminbff")
                        .doesNotStartWith("com.deepcommerce.configuration")
                        .doesNotStartWith("com.deepcommerce.adapterframework"));
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("commerce");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(34);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.commerce")).isNotNull();
        assertThat(context.containsBean("orderController")).isFalse();
        assertThat(context.containsBean("schedulerEngine")).isFalse();
        assertThat(context.containsBean("mongoClient")).isFalse();
        assertThat(context.containsBean("redisConnectionFactory")).isFalse();
        assertThat(context.containsBean("elasticsearchClient")).isFalse();
    }

    @Test
    void commerceArtifactHasNoPaymentOrAdminApplicationCode() {
        assertThat(ClassUtils.isPresent("com.deepcommerce.payment.PaymentApplication", getClass().getClassLoader()))
                .isFalse();
        assertThat(ClassUtils.isPresent("com.deepcommerce.adminbff.AdminBffApplication", getClass().getClassLoader()))
                .isFalse();
    }

    @Test
    void oldDatabaseBootstrapsKeepTheirExistingJpaScope() {
        verifyLegacyJpaScope(CartApplication.class, CartOwnership.class.getPackageName());
        verifyLegacyJpaScope(OrderApplication.class, OrderOwnership.class.getPackageName());
    }

    private void verifyLegacyJpaScope(Class<?> application, String ownershipPackage) {
        assertThat(application.getAnnotation(EntityScan.class).basePackages())
                .noneMatch(base -> ownershipPackage.equals(base) || ownershipPackage.startsWith(base + "."));
        assertThat(application.getAnnotation(EnableJpaRepositories.class).basePackages())
                .noneMatch(base -> ownershipPackage.equals(base) || ownershipPackage.startsWith(base + "."));
    }

    private ConfigurableApplicationContext start(String role, SellingScopeAssignments assignments) {
        return start(role, assignments, null);
    }

    private ConfigurableApplicationContext start(String role, SellingScopeAssignments assignments,
            CommerceIdentitySource identities) {
        return start(role, assignments, identities, null);
    }

    private ConfigurableApplicationContext start(String role, SellingScopeAssignments assignments,
            CommerceIdentitySource identities, OrderExportArtifacts artifacts) {
        return start(role, assignments, identities, artifacts, null);
    }

    private ConfigurableApplicationContext start(String role, SellingScopeAssignments assignments,
            CommerceIdentitySource identities, OrderExportArtifacts artifacts, ThreadLocal<Boolean> loseCommitAcknowledgement,
            String... overrides) {
        return start(role, assignments, identities, artifacts, loseCommitAcknowledgement, null, overrides);
    }

    private ConfigurableApplicationContext start(String role, SellingScopeAssignments assignments,
            CommerceIdentitySource identities, OrderExportArtifacts artifacts, ThreadLocal<Boolean> loseCommitAcknowledgement,
            CheckoutCustomerAssignment customer, String... overrides) {
        var application = CommerceRuntimeApplication.application();
        if (customer != null) {
            application.addInitializers(context -> context.getBeanFactory().registerSingleton("testCheckoutCustomer", customer));
        }
        if (assignments != null) {
            application.addInitializers(context -> context.getBeanFactory().registerSingleton("testSellingScopeAssignments", assignments));
        }
        if (identities != null) {
            application.addInitializers(context -> context.getBeanFactory().registerSingleton("testCommerceIdentities", identities));
        }
        if (artifacts != null) {
            application.addInitializers(context -> context.getBeanFactory().registerSingleton("testOrderExportArtifacts", artifacts));
        }
        if (loseCommitAcknowledgement != null) {
            application.addInitializers(context -> context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof PlatformTransactionManager)) {
                        return bean;
                    }
                    var proxy = new ProxyFactory(bean);
                    proxy.addAdvice((MethodInterceptor) invocation -> {
                        Object response = invocation.proceed();
                        if ("commit".equals(invocation.getMethod().getName())
                                && invocation.getArguments()[0] instanceof org.springframework.transaction.TransactionStatus status
                                && status.isNewTransaction()
                                && Boolean.TRUE.equals(loseCommitAcknowledgement.get())) {
                            loseCommitAcknowledgement.remove();
                            throw new TransactionSystemException("Fixture commit acknowledgement lost");
                        }
                        return response;
                    });
                    return proxy.getProxy();
                }
            }));
        }
        var args = new ArrayList<>(List.of(
                "--CE_COMMERCE_ROLE=" + role, "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.rabbitmq.host=" + rabbit.getHost(),
                "--spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbit.getAdminPassword()));
        args.addAll(List.of(overrides));
        return application.run(args.toArray(String[]::new));
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        return get(port, path, null);
    }

    private HttpResponse<String> get(int port, String path, String authorization) throws Exception {
        return request(port, path, authorization, "GET");
    }

    private HttpResponse<String> request(int port, String path, String authorization, String method) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).method(method, HttpRequest.BodyPublishers.noBody());
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String exportMetadataPath(String resource, TransactionScope scope) {
        return "/internal/commerce/order-export-jobs" + resource + "?tenant=" + scope.tenantId().value()
                + "&maison=" + scope.maisonId().value() + "&market=" + scope.marketId().value()
                + "&seller=" + scope.sellingLegalEntityId().value();
    }

    private static List<String> exportGrant(String capability, int index, TransactionScope scope, String audience, String subject) {
        String prefix = "--ce.order-export." + capability + ".grants[" + index + "].";
        return List.of(prefix + "issuer=" + GUEST_ISSUER, prefix + "audience=" + audience, prefix + "subject=" + subject,
                prefix + "tenant=" + scope.tenantId().value(), prefix + "maison=" + scope.maisonId().value(),
                prefix + "market=" + scope.marketId().value(), prefix + "seller=" + scope.sellingLegalEntityId().value());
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
            relayContext.getBean(OutboxRelayPoller.class).pollAndRelay();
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
