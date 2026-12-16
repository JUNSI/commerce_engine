package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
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
import org.springframework.test.context.jdbc.Sql;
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
@Sql({"/db/ce-application/commerce/V22__order_ownership.sql",
        "/db/ce-application/commerce/V23__cart_and_order_line_ownership.sql"})
class CommerceOwnershipReadMySqlTest {
    @Configuration
    @EntityScan(basePackageClasses = {OrderOwnershipRepository.class, CartOwnershipRepository.class})
    @EnableJpaRepositories(basePackageClasses = {OrderOwnershipRepository.class, CartOwnershipRepository.class})
    @Import(CommerceOwnershipOperations.class)
    static class Config {}

    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired CommerceOwnershipOperations reads;
    @Autowired JdbcTemplate jdbc;

    private static final TransactionScope GRANT = TransactionScope.builder()
            .tenantId("Tenant-A").maisonId("Maison").marketId("FR").sellingEntityId("Seller").build();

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
        assertThat(reads.findOrderByNumber(Set.of(GRANT), "A")).get().extracting("orderId").isEqualTo(3L);
        assertThat(reads.findOrderByNumber(Set.of(GRANT), "a")).isEmpty();
        assertThat(reads.findCartById(Set.of(GRANT), 3L)).isPresent();
        for (long id : new long[]{1, 2, 4, 5, 6, 8, 9, 10}) {
            assertThat(reads.findCartById(Set.of(GRANT), id)).isEmpty();
        }
        for (int i = 0; i < 2; i++) {
            var page = PageRequest.of(i, 1);
            long expected = i == 0 ? 3 : 7;
            var orders = reads.pageOrders(Set.of(GRANT), page);
            var carts = reads.pageCarts(Set.of(GRANT), page);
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
        var grants = Set.of(GRANT, other);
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
        assertThatThrownBy(() -> reads.pageOrders(Set.of(), PageRequest.of(0, 1))).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> reads.pageCarts(Set.of(GRANT, otherTenant), PageRequest.of(0, 1)))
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
