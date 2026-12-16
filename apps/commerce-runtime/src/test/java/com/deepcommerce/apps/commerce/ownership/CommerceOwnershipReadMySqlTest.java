package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.util.Optional;
import java.util.List;
import java.util.Date;
import java.time.Instant;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = CommerceOwnershipReadMySqlTest.Config.class)
class CommerceOwnershipReadMySqlTest {
    @Configuration
    @EntityScan(basePackageClasses = {OrderOwnershipRepository.class, CartOwnershipRepository.class})
    @EnableJpaRepositories(basePackageClasses = {OrderOwnershipRepository.class, CartOwnershipRepository.class})
    @Import(CommerceOwnershipOperations.class)
    static class Config {
        @org.springframework.context.annotation.Bean
        SellingScopeAssignments approvedAssignments() {
            return () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(GRANT)));
        }
    }

    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
    }

    @BeforeAll
    static void schema() {
        String dir = "db/ce-application/commerce/";
        new ResourceDatabasePopulator(
                new ClassPathResource(dir + "V22__order_ownership.sql"),
                new ClassPathResource(dir + "V23__cart_and_order_line_ownership.sql"),
                new ClassPathResource(dir + "V39__ownership_principal_keys.sql"))
                .execute(new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
    }

    @Autowired CommerceOwnershipOperations reads;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private static final TransactionScope GRANT = TransactionScope.builder()
            .tenantId("Tenant-A").maisonId("Maison").marketId("FR").sellingEntityId("Seller").build();

    private record Access(CommerceIdentityVerifier.ReadAccess order, CommerceIdentityVerifier.ReadAccess cart,
                          CommerceIdentityVerifier.WriteAccess createOrder, CommerceIdentityVerifier.WriteAccess createCart) {}

    private Access signedCustomer(String subject, long customerId, TransactionScope target) throws Exception {
        String issuer = "https://issuer.example.invalid";
        var key = new RSAKeyGenerator(2048).keyID("test").generate();
        var binding = new CommerceIdentitySource.Binding(target.tenantId(), Kind.CUSTOMER, issuer, "store",
                new JWKSet(key.toPublicJWK()),
                Set.of(new CommerceIdentitySource.ReadGrant(subject, ReadOperation.ORDER_READ, target),
                        new CommerceIdentitySource.ReadGrant(subject, ReadOperation.CART_READ, target)),
                Set.of(new CommerceIdentitySource.WriteGrant(subject, WriteOperation.ORDER_WRITE, target, customerId),
                        new CommerceIdentitySource.WriteGrant(subject, WriteOperation.CART_WRITE, target, customerId)));
        var beans = new StaticListableBeanFactory();
        beans.addBean("authority", new CommerceIdentitySource() {
            public Optional<Snapshot> activeSnapshot() { return Optional.of(new Snapshot(List.of(binding))); }
            public TokenStatus status(Binding authority, String bearer, String verifiedSubject) {
                return binding.equals(authority) && subject.equals(verifiedSubject) ? TokenStatus.ACTIVE : TokenStatus.REVOKED;
            }
        });
        var verifier = new CommerceIdentityVerifier(beans.getBeanProvider(CommerceIdentitySource.class), new MockEnvironment());
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(),
                new JWTClaimsSet.Builder().issuer(issuer).subject(subject).audience("store").jwtID("fixture")
                        .expirationTime(Date.from(Instant.now().plusSeconds(120))).build());
        token.sign(new RSASSASigner(key));
        String bearer = "Bearer " + token.serialize();
        return new Access(verifier.authorize(bearer, target.tenantId(), Kind.CUSTOMER, ReadOperation.ORDER_READ),
                verifier.authorize(bearer, target.tenantId(), Kind.CUSTOMER, ReadOperation.CART_READ),
                verifier.authorizeWrite(bearer, target.tenantId(), Kind.CUSTOMER, WriteOperation.ORDER_WRITE, target),
                verifier.authorizeWrite(bearer, target.tenantId(), Kind.CUSTOMER, WriteOperation.CART_WRITE, target));
    }

    @Test
    void verifiedCreationIsVisibleOnlyToTheExactPrincipalAndOperation() throws Exception {
        var owner = signedCustomer("René", 91, GRANT);
        var other = signedCustomer("Rene", 92, GRANT);
        reads.saveNewOrder(501, "Order-A", owner.createOrder(), GRANT);
        reads.saveNewCart(502, owner.createCart(), GRANT);
        assertThat(reads.order(owner.order(), "Order-A")).get().extracting("orderId").isEqualTo(501L);
        assertThat(reads.order(owner.order(), "order-a")).isEmpty();
        assertThat(reads.cart(owner.cart(), 502L)).isPresent();
        assertThat(jdbc.queryForObject("SELECT customer_id FROM cart_ownership WHERE cart_id=502", Long.class)).isEqualTo(91);
        assertThat(reads.order(other.order(), "Order-A")).isEmpty();
        assertThat(reads.cart(other.cart(), 502L)).isEmpty();
        assertThat(reads.orders(other.order(), PageRequest.of(0, 1)).getTotalElements()).isZero();
        assertThat(reads.carts(owner.cart(), PageRequest.of(0, 1)).getTotalElements()).isOne();
        assertThatThrownBy(() -> reads.order(owner.cart(), "Order-A")).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.cart(owner.order(), 502L)).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.saveNewCart(503, owner.createOrder(), GRANT)).isInstanceOf(DcException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void requiresApprovedScopeAndRollsBackWithCaller() throws Exception {
        var owner = signedCustomer("owner", 99, GRANT);
        var different = TransactionScope.builder().tenantId("Tenant-A").maisonId("Maison")
                .marketId("FR").sellingEntityId("Other").build();
        var unapproved = signedCustomer("owner", 99, different);
        assertThatThrownBy(() -> reads.saveNewOrder(601, "rollback", owner.createOrder(), GRANT))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        var tx = new TransactionTemplate(transactions);
        for (var access : List.of(owner, unapproved)) {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                reads.saveNewOrder(601, "rollback", owner.createOrder(), GRANT);
                reads.saveNewCart(602, access.createCart(), different);
            })).isInstanceOf(DcException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership WHERE order_id=601", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cart_ownership WHERE cart_id=602", Integer.class)).isZero();
        }
    }

    private OwnershipSelection service(Set<TransactionScope> grants) {
        return new OwnershipSelection("Tenant-A", Kind.SERVICE, "issuer", "worker", grants);
    }

    private void insert(long id, String number, String tenant, String maison, String market, String seller) {
        jdbc.update("INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_entity_id)"
                + " VALUES (?,?,?,?,?,?)", id, number, tenant, maison, market, seller);
        jdbc.update("INSERT INTO cart_ownership(cart_id,tenant_id,maison_id,market_id,selling_entity_id)"
                + " VALUES (?,?,?,?,?)", id, tenant, maison, market, seller);
    }

    @Test
    void exactTupleFiltersBothContentAndCountBeforePagination() {
        insert(1, "A", "tenant-a", "Maison", "FR", "Seller");
        insert(2, "A", "Tenant-A", "Mais贸n", "FR", "Seller");
        insert(3, "A", "Tenant-A", "Maison", "FR", "Seller");
        insert(4, "A", "Tenant-A", "Maison", "fr", "Seller");
        insert(5, "A", "Tenant-A", "Maison", "FR", "seller");
        insert(6, "A", "Tenant-A", null, "FR", "Seller");
        insert(7, "B", "Tenant-A", "Maison", "FR", "Seller");
        insert(8, "A", "Tenant-A", "Maison", "FR", "Seller ");
        insert(9, "A", "Tenant-A", "Other", "FR", "Seller");
        insert(10, "A", "Tenant-A", "Maison", "US", "Other");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership WHERE tenant_id='Tenant-A'",
                Long.class)).isEqualTo(10);
        assertThat(reads.findOrderByNumber(service(Set.of(GRANT)), "A")).get().extracting("orderId").isEqualTo(3L);
        assertThat(reads.findOrderByNumber(service(Set.of(GRANT)), "a")).isEmpty();
        assertThat(reads.findCartById(service(Set.of(GRANT)), 3L)).isPresent();
        for (long id : new long[]{1, 2, 4, 5, 6, 8, 9, 10}) {
            assertThat(reads.findCartById(service(Set.of(GRANT)), id)).isEmpty();
        }
        for (int i = 0; i < 2; i++) {
            var page = PageRequest.of(i, 1);
            long expected = i == 0 ? 3 : 7;
            var orders = reads.pageOrders(service(Set.of(GRANT)), page);
            var carts = reads.pageCarts(service(Set.of(GRANT)), page);
            assertThat(orders.getTotalElements()).isEqualTo(2);
            assertThat(carts.getTotalElements()).isEqualTo(2);
            assertThat(orders.getContent()).extracting("orderId").containsExactly(expected);
            assertThat(carts.getContent()).extracting("cartId").containsExactly(expected);
        }
    }

    @Test
    void multipleGrantsUseOneGlobalPageWithoutCombiningIndependentDimensions() {
        var other = TransactionScope.builder().tenantId("Tenant-A")
                .maisonId("Second").marketId("US").sellingEntityId("Distributor").build();
        var grants = service(Set.of(GRANT, other));
        insert(10, "same", "Tenant-A", "Second", "US", "Distributor");
        insert(11, "mixed", "Tenant-A", "Maison", "US", "Distributor");
        insert(12, "same", "Tenant-A", "Maison", "FR", "Seller");
        insert(13, "mixed", "Tenant-A", "Second", "FR", "Seller");
        assertThat(reads.findOrderByNumber(grants, "mixed")).isEmpty();
        assertThat(reads.findCartById(grants, 11L)).isEmpty();
        assertThat(reads.findCartById(grants, 13L)).isEmpty();
        assertThatThrownBy(() -> reads.findOrderByNumber(grants, "same")).isInstanceOf(DcException.class);
        var orders = reads.pageOrders(grants, PageRequest.of(0, 1));
        var carts = reads.pageCarts(grants, PageRequest.of(1, 1));
        assertThat(orders.getTotalElements()).isEqualTo(2);
        assertThat(carts.getTotalElements()).isEqualTo(2);
        assertThat(orders.getContent()).extracting("orderId").containsExactly(10L);
        assertThat(carts.getContent()).extracting("cartId").containsExactly(12L);
    }

    @Test
    void tenantIndexIsAvailableForTheExactCountPredicate() {
        insert(1, "A", "Tenant-A", "Maison", "FR", "Seller");
        insert(2, "B", "Tenant-B", "Maison", "FR", "Seller");
        for (String table : Set.of("order_ownership", "cart_ownership")) {
            var sql = "EXPLAIN SELECT COUNT(*) FROM " + table + " o" + OwnershipSelection.WHERE;
            var plans = new NamedParameterJdbcTemplate(jdbc).queryForList(sql,
                    Map.of("tenant", "Tenant-A", "tuples", "[[\"Maison\",\"FR\",\"Seller\"]]"));
            assertThat(plans).anyMatch(row -> "o".equals(row.get("table"))
                    && String.valueOf(row.get("possible_keys")).contains("idx_" + table + "_tenant"));
        }
    }

    @Test
    void emptyAndMixedTenantGrantsAreRejected() {
        var otherTenant = TransactionScope.builder().tenantId("tenant-a")
                .maisonId("Maison").marketId("FR").sellingEntityId("Seller").build();
        assertThatThrownBy(() -> reads.pageOrders(service(Set.of()), PageRequest.of(0, 1))).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.pageCarts(service(Set.of(GRANT, otherTenant)), PageRequest.of(0, 1)))
                .isInstanceOf(DcException.class);
    }

    @Test
    void personalReadsRequireExactIssuerKindAndSubjectBeforeCountAndPage() {
        insert(1, "same", "Tenant-A", "Maison", "FR", "Seller");
        var customer = new OwnershipSelection("Tenant-A", Kind.CUSTOMER, "a:b", "c", Set.of(GRANT));
        var guest = new OwnershipSelection("Tenant-A", Kind.GUEST, "a:b", "c", Set.of(GRANT));
        var other = new OwnershipSelection("Tenant-A", Kind.CUSTOMER, "a", "b:c", Set.of(GRANT));
        for (long id = 2; id <= 4; id++) {
            insert(id, "same", "Tenant-A", "Maison", "FR", "Seller");
            byte[] key = PrincipalKey.digest(id == 2 ? Kind.GUEST : Kind.CUSTOMER,
                    id == 3 ? "a" : "a:b", id == 3 ? "b:c" : "c");
            jdbc.update("UPDATE order_ownership SET principal_key=? WHERE order_id=?", key, id);
            jdbc.update("UPDATE cart_ownership SET principal_key=? WHERE cart_id=?", key, id);
        }
        assertThat(reads.findCartById(customer, 1L)).isEmpty();
        assertThat(reads.findCartById(customer, 2L)).isEmpty();
        assertThat(reads.findCartById(customer, 3L)).isEmpty();
        assertThat(reads.findOrderByNumber(customer, "same")).get().extracting("orderId").isEqualTo(4L);
        assertThat(reads.findOrderByNumber(guest, "same")).get().extracting("orderId").isEqualTo(2L);
        assertThat(reads.findOrderByNumber(other, "same")).get().extracting("orderId").isEqualTo(3L);
        var orders = reads.pageOrders(customer, PageRequest.of(0, 1));
        var carts = reads.pageCarts(customer, PageRequest.of(0, 1));
        assertThat(orders.getTotalElements()).isEqualTo(1);
        assertThat(carts.getTotalElements()).isEqualTo(1);
        assertThat(orders.getContent()).extracting("orderId").containsExactly(4L);
        assertThat(carts.getContent()).extracting("cartId").containsExactly(4L);
    }

    @Test
    void missingPrincipalCannotFallBackToServiceScope() {
        assertThatThrownBy(() -> new OwnershipSelection("Tenant-A", null, "a", "b", Set.of(GRANT)))
                .isInstanceOf(DcException.class);
        assertThatThrownBy(() -> new OwnershipSelection("Tenant-A", Kind.GUEST, null, "b", Set.of(GRANT)))
                .isInstanceOf(DcException.class);
        assertThatThrownBy(() -> new OwnershipSelection("Tenant-A", Kind.CUSTOMER, "a", " ", Set.of(GRANT)))
                .isInstanceOf(DcException.class);
        assertThatThrownBy(() -> new OwnershipSelection("tenant-a", Kind.SERVICE, "a", "b", Set.of(GRANT)))
                .isInstanceOf(DcException.class);
    }

    @Test
    void absentGrantFailsClosedAndNoTenantOnlyReadSurvives() {
        assertThatThrownBy(() -> reads.pageOrders(null, PageRequest.of(0, 1))).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.pageCarts(null, PageRequest.of(0, 1))).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.findOrderByNumber(null, "A")).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.findCartById(null, 1L)).isInstanceOf(DcException.class);
        for (var repo : new Class<?>[]{OrderOwnershipRepository.class, CartOwnershipRepository.class}) {
            assertThat(repo.getMethods()).extracting("name").containsExactly("save");
        }
    }
}
