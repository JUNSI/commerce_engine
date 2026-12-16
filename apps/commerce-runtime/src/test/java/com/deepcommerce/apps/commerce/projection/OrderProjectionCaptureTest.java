package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.adapter.amqp.OrderEventPublisher;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderRepository;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import com.deepcommerce.platform.outbox.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** Real Spring/JPA writes with no broker or search client in the API context. */
class OrderProjectionCaptureTest {
    private AnnotationConfigApplicationContext context;
    private EntityManager em;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private OrderSearchEventListener listener;
    private String tenant = "tenant-A";
    private long version;

    @BeforeEach
    void start() {
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles("commerce-api");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",
                Map.of("ce.order-search.capture-enabled", "true")));
        context.register(Database.class, OrderProjectionConfiguration.class);
        context.registerBean(OutboxCreationFactsProvider.class, () -> (type, id) -> {
            assertThat(type).isEqualTo("order");
            assertThat(Long.parseLong(id)).isPositive();
            return new OutboxCreationFacts(tenant, "order-service", version,
                    "synthetic-trace", "release-12", null, "WEB", null, null);
        });
        context.refresh();
        em = SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));
        jdbc = context.getBean(JdbcTemplate.class);
        tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        listener = context.getBean(OrderSearchEventListener.class);
    }

    @AfterEach void close() { context.close(); }

    @Test
    void offlineSearchDoesNotBlockOrderAndFinalRevisionIsRecoverableWithoutCustomerFields() throws Exception {
        Long id = tx.execute(status -> {
            var order = create();
            listener.requestProjection(order);
            assign(order, "Maison-A");
            assertThat(count("outbox_events")).isZero();
            return order.getId();
        });
        assertThat(count("orders")).isOne();
        assertThat(count("order_ownership")).isOne();
        assertThat(count("outbox_events")).isOne();
        var origin = jdbc.queryForMap("SELECT * FROM outbox_events");
        assertThat(origin.get("event_id")).isNotNull();
        assertThat(origin.get("processed_at")).isNull();
        assertThat(origin.get("aggregate_id")).isEqualTo(id.toString());
        assertThat(origin.get("aggregate_version")).isEqualTo(0L);
        assertThat(origin.get("event_type")).isEqualTo(OrderProjectionSnapshot.EVENT_TYPE);
        assertThat(origin.get("destination")).isEqualTo(OrderProjectionSnapshot.ROUTING_KEY);
        var raw = jdbc.queryForObject("SELECT payload FROM outbox_events", String.class);
        assertThat(raw).doesNotContain("customer", "private", "address", "riskDecision");
        var snapshot = new ObjectMapper().readValue(raw, OrderProjectionSnapshot.class);
        assertThat(snapshot).isEqualTo(new OrderProjectionSnapshot(id, 0, tenant, "Maison-A", "CN",
                "Seller-A", "SYNTHETIC", "WEB", "DRAFT", "release-12"));

        tx.executeWithoutResult(status -> listener.requestProjection(em.find(Order.class, id)));
        assertThat(count("outbox_events")).isOne();
        version = 1;
        tx.executeWithoutResult(status -> {
            var order = em.find(Order.class, id);
            listener.requestProjection(order);
            order.setStatus("PAID");
        });
        assertThat(count("outbox_events")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_events WHERE aggregate_version=1", String.class))
                .contains("PAID");
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_events WHERE aggregate_version=0", String.class))
                .isEqualTo(raw);
    }

    @Test
    void orderServiceCreationSchedulesCaptureBeforeTheOuterCommandAssignsOwnership() {
        var repository = new JpaRepositoryFactory(em).getRepository(OrderRepository.class);
        var publisher = org.mockito.Mockito.mock(OrderEventPublisher.class);
        var service = new OrderService(repository, null, null, null, publisher, null, listener);
        String number = tx.execute(status -> {
            var saved = service.createOrder(42L, BigDecimal.TEN, "CNY", java.util.List.of());
            assign(saved, "Maison-A");
            return saved.getOrderNo();
        });
        org.mockito.Mockito.verify(publisher).publishOrderCreated(number);
        assertThat(count("orders")).isOne();
        assertThat(count("order_ownership")).isOne();
        assertThat(count("outbox_events")).isOne();
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_events", String.class)).contains(number);
    }

    @Test
    void missingOrPartialOwnershipAndWrongCaseTenantRollBackEverything() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> create()))
                .isInstanceOf(org.springframework.dao.EmptyResultDataAccessException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> assign(create(), null)))
                .isInstanceOf(IllegalArgumentException.class);
        tenant = "tenant-a";
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> assign(create(), "Maison-A")))
                .hasMessageContaining("ownership");
        assertEmpty();
    }

    @Test
    void staleVersionAndExplicitRollbackLeaveNoProjectionOrOrder() {
        version = 3;
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> assign(create(), "Maison-A")))
                .hasMessageContaining("pinned");
        version = 0;
        tx.executeWithoutResult(status -> {
            assign(create(), "Maison-A");
            status.setRollbackOnly();
        });
        assertEmpty();
    }

    @Test
    void outboxFailureRollsBackEvenAfterOrderAndAssignmentWereFlushed() {
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_fixture CHECK (tenant_id <> 'tenant-A')");
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> assign(create(), "Maison-A")))
                .hasStackTraceContaining("REJECT_FIXTURE");
        assertEmpty();
    }

    @Test
    void detachedOrderAndNonTransactionalCallsCannotCreateFacts() {
        var detached = new Order();
        detached.setId(1L);
        assertThatThrownBy(() -> listener.requestProjection(detached)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> listener.requestProjection(detached)))
                .isInstanceOf(IllegalStateException.class);
        assertEmpty();
    }

    private Order create() {
        var order = new Order();
        order.setOrderNo("SYNTHETIC");
        order.setChannel("WEB");
        order.setStatus("DRAFT");
        order.setCurrency("CNY");
        order.setTotalAmount(BigDecimal.TEN);
        order.setCustomerExternalId("private-customer");
        order.setCustomerId(42L);
        em.persist(order);
        listener.requestProjection(order);
        return order;
    }

    private void assign(Order order, String maison) {
        var owner = new OrderOwnership();
        owner.setOrderId(order.getId());
        owner.setOrderNo(order.getOrderNo());
        owner.setTenantId("tenant-A");
        owner.setMaisonId(maison);
        owner.setMarketId("CN");
        owner.setSellingEntityId("Seller-A");
        em.persist(owner);
    }

    private int count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class); }
    private void assertEmpty() {
        assertThat(count("orders")).isZero();
        assertThat(count("order_ownership")).isZero();
        assertThat(count("outbox_events")).isZero();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = OutboxEventRepository.class)
    @Import(OutboxWriter.class)
    static class Database {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setManagedTypes(PersistenceManagedTypes.of(Order.class.getName(), OrderOwnership.class.getName(),
                    OutboxEvent.class.getName()));
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop",
                    "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            return factory;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }
    }
}
