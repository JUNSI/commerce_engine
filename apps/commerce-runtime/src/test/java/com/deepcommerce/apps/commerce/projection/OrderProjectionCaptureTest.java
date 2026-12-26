package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.adapter.amqp.OrderEventPublisher;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderRepository;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;
import com.deepcommerce.order.infrastructure.event.OrderProjectionFacts;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import com.deepcommerce.platform.outbox.*;
import com.deepcommerce.platform.consumer.*;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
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

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
    private boolean misbound;

    @BeforeEach
    void start() {
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles("commerce-api");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",
                Map.of("ce.order-search.capture-enabled", "true")));
        context.register(Database.class, OrderProjectionConfiguration.class);
        context.registerBean(OutboxCreationFactsProvider.class, () -> (type, id) -> {
            throw new AssertionError("Projection must never use the original-number publisher lookup");
        });
        context.registerBean(OrderProjectionFacts.class, () -> (id, number) -> {
            assertThat(id).isPositive();
            assertThat(jdbc.queryForObject("SELECT order_no FROM orders WHERE id=?", String.class, id))
                    .isEqualTo(number);
            return new OutboxCreationFacts(tenant, "order-service", version,
                    "synthetic-trace", "release-12", null, "WEB", null, misbound ? Long.toString(id) : number);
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
    void numericOriginalNumberMayEqualAnotherMaisonsPrimaryKeyWithoutSharingFacts() {
        long first = tx.execute(status -> {
            var order = create();
            assign(order, "Maison-A");
            return order.getId();
        });
        long second = tx.execute(status -> {
            var order = create(Long.toString(first));
            assign(order, "Maison-B");
            return order.getId();
        });
        assertThat(second).isNotEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT biz_key FROM outbox_events WHERE aggregate_id=?",
                String.class, Long.toString(second))).isEqualTo(Long.toString(first));
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_events WHERE aggregate_id=?",
                String.class, Long.toString(first))).contains("Maison-A").doesNotContain("Maison-B");
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_events WHERE aggregate_id=?",
                String.class, Long.toString(second))).contains("Maison-B").doesNotContain("Maison-A");
    }

    @Test
    void wrongOriginalNumberCannotSupplyAnotherOrdersReleaseEvenAtTheSameVersion() {
        misbound = true;
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> assign(create(), "Maison-A")))
                .hasMessageContaining("pinned");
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

    private CloudEvent original(long revision) {
        String id = jdbc.queryForObject("SELECT event_id FROM outbox_events WHERE aggregate_version=?", String.class, revision);
        var envelope = context.getBean(OrderSearchProjectionOrigin.class).load(id).envelope();
        var format = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE);
        return format.deserialize(format.serialize(envelope));
    }

    @Test
    void corruptBusinessKeyBlocksReplayAndCannotBeReusedForTheSameRevision() {
        long id = tx.execute(status -> {
            var order = create();
            assign(order, "Maison-A");
            return order.getId();
        });
        String eventId = original(0).getId();
        jdbc.update("UPDATE outbox_events SET biz_key=? WHERE event_id=?", Long.toString(id), eventId);
        var origins = context.getBean(OrderSearchProjectionOrigin.class);
        assertThatThrownBy(() -> origins.load(eventId)).isInstanceOf(InvalidInboxEventException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> listener.requestProjection(em.find(Order.class, id))))
                .hasMessageContaining("Conflicting projection origin");
        assertThat(count("outbox_events")).isOne();
    }

    @Test
    void storedOriginRejectsChangedPayloadScopeHeadersAndDeletedOrders() {
        tx.executeWithoutResult(status -> assign(create(), "Maison-A"));
        var event = original(0);
        var reader = new OrderSearchProjectionReader(context.getBean(OrderSearchProjectionOrigin.class));
        assertThat(reader.read(event).maisonId()).isEqualTo("Maison-A");
        for (var invalid : java.util.List.of(CloudEventBuilder.from(event).withId("unknown").build(),
                CloudEventBuilder.from(event).withSubject("999").build(),
                CloudEventBuilder.from(event).withExtension("releaseid", "other").build(),
                CloudEventBuilder.from(event).withExtension("tenantid", "tenant-a").build(),
                CloudEventBuilder.from(event).withExtension("aggregateversion", "1").build(),
                CloudEventBuilder.from(event).withData("application/json", new byte[]{123,125}).build())) {
            assertThatThrownBy(() -> reader.read(invalid)).isInstanceOf(InvalidInboxEventException.class);
        }
        jdbc.update("UPDATE order_ownership SET maison_id='maison-a'");
        assertThatThrownBy(() -> reader.read(event)).isInstanceOf(InboxReconciliationRequiredException.class);
        jdbc.update("UPDATE order_ownership SET maison_id='Maison-A'");
        jdbc.update("UPDATE orders SET is_deleted=true");
        assertThatThrownBy(() -> reader.read(event)).isInstanceOf(InboxReconciliationRequiredException.class);
    }

    @Test
    void realClientRetriesOriginalAfter503AndChecksConflictsAgainstTheStoredRevision() throws Exception {
        Long id = tx.execute(status -> {
            var saved = create();
            assign(saved, "Maison-A");
            return saved.getId();
        });
        var first = original(0);
        var config = new OrderSearchWorkerConfiguration();
        var mapper = new ObjectMapper();
        try (var server = new SearchHttpFixture();
             var transport = config.orderSearchTransport(server.endpoint(), mapper, 2000)) {
            var worker = config.orderSearchMaterializer(transport,
                    new OrderSearchProjectionReader(context.getBean(OrderSearchProjectionOrigin.class)), mapper);
            server.offline = true;
            assertThatThrownBy(() -> worker.project(first)).isInstanceOf(RetryableInboxException.class);
            assertThat(count("orders")).isOne();
            assertThat(server.writes.get()).isZero();
            server.offline = false;
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
            assertThat(server.source.get("projectionEventId").asText()).isEqualTo(first.getId());
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.DUPLICATE);
            version = 1;
            tx.executeWithoutResult(status -> {
                var order = em.find(Order.class, id);
                order.setStatus("PAID");
                listener.requestProjection(order);
            });
            var next = original(1);
            assertThat(worker.project(next)).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.SUPERSEDED);
            assertThat(server.writes.get()).isEqualTo(2);
            assertThat(server.source.get("status").asText()).isEqualTo("PAID");
            assertThat(server.source.get("projectionEventId").asText()).isEqualTo(next.getId());
            server.source.put("projectionEventId", "unproven");
            assertThatThrownBy(() -> worker.project(first)).isInstanceOf(InboxReconciliationRequiredException.class);
        }
    }

    @Test
    void unsafeIndexOrModifiedSourceCannotAcknowledgeAProjection() throws Exception {
        tx.executeWithoutResult(status -> assign(create(), "Maison-A"));
        var event = original(0);
        var config = new OrderSearchWorkerConfiguration();
        var mapper = new ObjectMapper();
        try (var server = new SearchHttpFixture();
             var transport = config.orderSearchTransport(server.endpoint(), mapper, 2000)) {
            var worker = config.orderSearchMaterializer(transport,
                    new OrderSearchProjectionReader(context.getBean(OrderSearchProjectionOrigin.class)), mapper);
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> worker.project(event)))
                    .isInstanceOf(IllegalStateException.class);
            server.async = true;
            assertThatThrownBy(() -> worker.project(event)).isInstanceOf(InboxReconciliationRequiredException.class);
            assertThat(server.writes.get()).isZero();
            server.async = false;
            server.rewrite = true;
            assertThatThrownBy(() -> worker.project(event)).isInstanceOf(InboxReconciliationRequiredException.class);
            assertThat(server.writes.get()).isOne();
        }
    }

    @Test
    void replayAndReadOnlyRegisterInExplicitApiMode() {
        var runner = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(OrderSearchReplayConfiguration.class,
                        OrderSearchReplayEndpoint.class, OrderSearchReadConfiguration.class, OrderSearchReadEndpoint.class)
                .withBean(EntityManager.class, () -> em)
                .withBean(JdbcTemplate.class, () -> jdbc)
                .withBean(ObjectMapper.class, () -> new ObjectMapper())
                .withBean(RabbitTemplate.class, () -> mock(RabbitTemplate.class));
        runner.withPropertyValues("spring.profiles.active=commerce-api").run(ctx ->
                assertThat(ctx).doesNotHaveBean(OrderSearchReplayEndpoint.class)
                        .doesNotHaveBean(OrderSearchReplayCommand.class)
                        .doesNotHaveBean(OrderSearchProjectionOrigin.class)
                        .doesNotHaveBean(OrderSearchReadEndpoint.class));
        var read = runner.withPropertyValues("ce.order-search.read.enabled=true",
                "ce.order-search.endpoint=http://127.0.0.1:9200");
        read.withPropertyValues("spring.profiles.active=commerce-api").run(ctx ->
                assertThat(ctx).hasSingleBean(OrderSearchReadEndpoint.class)
                        .hasSingleBean(OrderSearchProjectionOrigin.class).doesNotHaveBean(OrderSearchReplayCommand.class)
                        .doesNotHaveBean(OrderSearchReplayEndpoint.class));
        read.withPropertyValues("spring.profiles.active=commerce-api", "ce.order-search.replay.enabled=true")
                .run(ctx -> assertThat(ctx).hasSingleBean(OrderSearchProjectionOrigin.class)
                        .hasSingleBean(OrderSearchReplayEndpoint.class).hasSingleBean(OrderSearchReadEndpoint.class));
        var enabled = runner.withPropertyValues("ce.order-search.replay.enabled=true");
        enabled.run(ctx -> assertThat(ctx).doesNotHaveBean(OrderSearchReplayCommand.class)
                .doesNotHaveBean(OrderSearchReplayEndpoint.class).doesNotHaveBean(OrderSearchProjectionOrigin.class));
        for (var profile : java.util.List.of("commerce-worker", "commerce-api,commerce-worker")) {
            read.withPropertyValues("spring.profiles.active=" + profile).run(ctx ->
                    assertThat(ctx).doesNotHaveBean(OrderSearchReadEndpoint.class));
            enabled.withPropertyValues("spring.profiles.active=" + profile).run(ctx ->
                    assertThat(ctx).doesNotHaveBean(OrderSearchReplayEndpoint.class)
                            .doesNotHaveBean(OrderSearchReplayCommand.class));
        }
        enabled.withPropertyValues("spring.profiles.active=commerce-api").run(ctx ->
                assertThat(ctx).hasSingleBean(OrderSearchReplayEndpoint.class)
                        .hasSingleBean(OrderSearchReplayCommand.class).hasSingleBean(OrderSearchProjectionOrigin.class));
    }

    @Test
    void malformedCredentialsAndAmbiguousTargetsNeverReachEitherAuthority() throws Exception {
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        var read = mock(OrderSearchAccess.class);
        var replay = mock(OrderSearchReplayAuthority.class);
        var rabbit = mock(RabbitTemplate.class);
        var origins = context.getBean(OrderSearchProjectionOrigin.class);
        beans.addBean("read", read);
        beans.addBean("replay", replay);
        var command = new OrderSearchReplayCommand(beans.getBeanProvider(OrderSearchReplayAuthority.class), origins, rabbit);
        var mapper = new ObjectMapper();
        try (var server = new SearchHttpFixture();
             var transport = OrderSearchWorkerConfiguration.transport(server.endpoint(), mapper, 2000)) {
            var endpoint = new OrderSearchReadEndpoint(beans.getBeanProvider(OrderSearchAccess.class), origins, transport, mapper);
            var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                    endpoint, new OrderSearchReplayEndpoint(command)).build();
            for (boolean lookup : new boolean[]{false, true}) {
                String url = lookup ? "/api/v1/orders/search" : "/internal/v1/order-search/events/event/replay";
                String body = """
                        {"tenant":"tenant-A","maison":"Maison-A","market":"CN","sellingEntity":"Seller-A"%s}
                        """.formatted(lookup ? ",\"kind\":\"CUSTOMER\",\"orderNo\":\"SYNTHETIC\"" : "");
                for (String header : java.util.List.of("Basic fixture", "Bearer ", "Bearer a b", "Bearer a,b")) {
                    mvc.perform(post(url).contentType("application/json").content(body).header("Authorization", header))
                            .andExpect(status().isUnauthorized());
                }
                for (String bad : java.util.List.of(body.replace("tenant-A", "default"), body.replace("Maison-A", "*"),
                        body.replace("\"CN\"", "1"), body.replace("\"maison\":\"Maison-A\",", ""),
                        body.replace("Seller-A", "Seller-A "), body.replace("{", "{\"tenant\":\"B\","),
                        body.replace("{", "{\"payload\":true,"), body + "{}",
                        lookup ? body.replace("\"CUSTOMER\"", "0") : body.replace("\"CN\"", "null"))) {
                    var response = mvc.perform(post(url).contentType("application/json").content(bad)
                                    .header("Authorization", "Bearer fixture"))
                            .andExpect(status().isBadRequest()).andReturn().getResponse();
                    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
                    assertThat(response.getContentAsByteArray()).isEmpty();
                }
            }
            assertThat(server.requests.get()).isZero();
            verifyNoInteractions(read, replay, rabbit);
        }
    }

    @Test
    void replayRevocationBeforePublicationAndAmbiguousAuthorityNeverSend() throws Exception {
        tx.executeWithoutResult(status -> assign(create(), "Maison-A"));
        var event = original(0);
        jdbc.update("UPDATE outbox_events SET processed_at=CURRENT_TIMESTAMP");
        var rabbit = mock(RabbitTemplate.class);
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        beans.addBean("replay", (OrderSearchReplayAuthority) (bearer, scope) -> calls.incrementAndGet() == 1);
        var command = new OrderSearchReplayCommand(beans.getBeanProvider(OrderSearchReplayAuthority.class),
                context.getBean(OrderSearchProjectionOrigin.class), rabbit);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(new OrderSearchReplayEndpoint(command)).build();
        var request = post("/internal/v1/order-search/events/" + event.getId() + "/replay")
                .header("Authorization", "Bearer fixture").contentType("application/json").content("""
                        {"tenant":"tenant-A","maison":"Maison-A","market":"CN","sellingEntity":"Seller-A"}
                        """);
        mvc.perform(request).andExpect(status().isForbidden());
        assertThat(calls.get()).isEqualTo(2);
        beans.addBean("second", (OrderSearchReplayAuthority) (bearer, scope) -> true);
        mvc.perform(request).andExpect(status().isServiceUnavailable());
        assertThat(calls.get()).isEqualTo(2);
        verifyNoInteractions(rabbit);
    }

    @Test
    void replayRequiresAnExactPublishedOriginAndConfirmedPrivateRouting() throws Exception {
        tx.executeWithoutResult(status -> assign(create(), "Maison-A"));
        var event = original(0);
        var rabbit = mock(RabbitTemplate.class);
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        var command = new OrderSearchReplayCommand(beans.getBeanProvider(OrderSearchReplayAuthority.class),
                context.getBean(OrderSearchProjectionOrigin.class), rabbit);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(new OrderSearchReplayEndpoint(command)).build();
        var url = "/internal/v1/order-search/events/" + event.getId() + "/replay";
        var payload = """
                {"tenant":"tenant-A","maison":"Maison-A","market":"CN","sellingEntity":"Seller-A"}
                """;
        java.util.function.Function<String, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>
                request = body -> post(url).header("Authorization", "Bearer fixture")
                        .contentType("application/json").content(body);
        mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
        beans.addBean("replay", (OrderSearchReplayAuthority) (bearer, scope) ->
                "Bearer fixture".equals(bearer) && "tenant-A".equals(scope.getTenantId()));
        mvc.perform(request.apply(payload).header("Authorization", "Bearer second")).andExpect(status().isUnauthorized());
        mvc.perform(request.apply(payload.replace("tenant-A", "tenant-B"))).andExpect(status().isForbidden());
        mvc.perform(request.apply(payload.replace("Maison-A", "Maison-B"))).andExpect(status().isNotFound());
        mvc.perform(request.apply(payload)).andExpect(status().isConflict());
        verifyNoInteractions(rabbit);
        jdbc.update("UPDATE outbox_events SET processed_at=CURRENT_TIMESTAMP");
        var connection = mock(org.springframework.amqp.rabbit.connection.ConnectionFactory.class);
        when(rabbit.getConnectionFactory()).thenReturn(connection);
        when(connection.isPublisherConfirms()).thenReturn(true);
        when(connection.isPublisherReturns()).thenReturn(true);
        when(rabbit.isMandatoryFor(any(Message.class))).thenReturn(true);
        var attempts = new java.util.HashSet<String>();
        doAnswer(invocation -> {
            Message message = invocation.getArgument(2);
            CorrelationData correlation = invocation.getArgument(3);
            assertThat(attempts.add(correlation.getId())).isTrue();
            assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.getId());
            assertThat(message.getMessageProperties().getDeliveryMode())
                    .isEqualTo(org.springframework.amqp.core.MessageDeliveryMode.PERSISTENT);
            var format = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE);
            assertThat(format.deserialize(message.getBody())).isEqualTo(event);
            if (attempts.size() == 1) correlation.setReturned(new org.springframework.amqp.core.ReturnedMessage(
                    message, 312, "NO_ROUTE", "", OrderSearchWorkerConfiguration.QUEUE));
            correlation.getFuture().complete(new CorrelationData.Confirm(attempts.size() != 2, null));
            return null;
        }).when(rabbit).send(eq(""), eq(OrderSearchWorkerConfiguration.QUEUE), any(Message.class), any(CorrelationData.class));
        mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
        mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
        mvc.perform(request.apply(payload)).andExpect(status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.eventId").value(event.getId()));
        assertThat(attempts).hasSize(3);
        assertThat(count("outbox_events")).isOne();
    }

    @Test
    void authorizedReadRequiresCurrentUntamperedProjectionAndRechecksOwnershipAfterIo() throws Exception {
        long orderId = tx.execute(status -> {
            var saved = create();
            assign(saved, "Maison-A");
            return saved.getId();
        });
        var event = original(0);
        var mapper = new ObjectMapper();
        var origins = context.getBean(OrderSearchProjectionOrigin.class);
        try (var server = new SearchHttpFixture();
             var transport = OrderSearchWorkerConfiguration.transport(server.endpoint(), mapper, 2000)) {
            var worker = new OrderSearchWorkerConfiguration().orderSearchMaterializer(transport,
                    new OrderSearchProjectionReader(origins), mapper);
            var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
            var endpoint = new OrderSearchReadEndpoint(beans.getBeanProvider(OrderSearchAccess.class), origins, transport, mapper);
            var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(endpoint).build();
            var payload = """
                    {"kind":"CUSTOMER","tenant":"tenant-A","maison":"Maison-A","market":"CN",
                     "sellingEntity":"Seller-A","orderNo":"SYNTHETIC"}
                    """;
            java.util.function.Function<String, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>
                    request = body -> post("/api/v1/orders/search").header("Authorization", "Bearer fixture")
                            .contentType("application/json").content(body);
            mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
            var checks = new java.util.concurrent.atomic.AtomicInteger();
            var revoke = new java.util.concurrent.atomic.AtomicBoolean();
            var remainingGrants = new java.util.concurrent.atomic.AtomicInteger(100);
            var version = new java.util.concurrent.atomic.AtomicLong();
            beans.addBean("authority", (OrderSearchAccess) (bearer, kind, scope, number) -> {
                if (remainingGrants.getAndDecrement() <= 0 || !"Maison-A".equals(scope.getMaisonId())) {
                    throw new com.deepcommerce.platform.error.DcException(
                        com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN);
                }
                return () -> {
                    if (checks.incrementAndGet() == 2 && revoke.get()) throw new com.deepcommerce.platform.error.DcException(
                            com.deepcommerce.platform.error.DcErrorCode.NOT_FOUND);
                    return new OrderSearchAccess.Revision(orderId, version.get(), "DRAFT", "WEB");
                };
            });
            mvc.perform(request.apply(payload.replace("Maison-A", "Maison-B"))).andExpect(status().isForbidden());
            mvc.perform(request.apply(payload).header("Authorization", "Bearer other")).andExpect(status().isUnauthorized());
            assertThat(server.requests.get()).isZero();
            server.offline = true;
            mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
            server.offline = false;
            worker.project(event);
            checks.set(0);
            var response = mvc.perform(request.apply(payload)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(mapper.readTree(response.getContentAsString())).isEqualTo(mapper.readTree("""
                    {"orderNo":"SYNTHETIC","status":"DRAFT","channel":"WEB","version":0}
                    """));
            assertThat(checks.get()).isEqualTo(2);
            checks.set(0);
            revoke.set(true);
            mvc.perform(request.apply(payload)).andExpect(status().isNotFound());
            revoke.set(false);
            remainingGrants.set(1);
            var denied = mvc.perform(request.apply(payload)).andExpect(status().isForbidden()).andReturn().getResponse();
            assertThat(denied.getContentAsByteArray()).isEmpty();
            assertThat(denied.getHeader("Cache-Control")).isEqualTo("no-store");
            remainingGrants.set(100);
            version.set(1);
            mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
            version.set(0);
            server.source.put("maisonId", "Maison-B");
            mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
            server.source.put("maisonId", "Maison-A").put("projectionEventId", "unknown");
            mvc.perform(request.apply(payload)).andExpect(status().isServiceUnavailable());
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "CE_TEST_ES_HOME", matches = ".+")
    void realSearchOutageAndRecovery(@org.junit.jupiter.api.io.TempDir(cleanup =
            org.junit.jupiter.api.io.CleanupMode.ON_SUCCESS) java.nio.file.Path directory) throws Exception {
        var mapper = new ObjectMapper();
        var origins = context.getBean(OrderSearchProjectionOrigin.class);
        try (var node = new LocalSearchNode(directory);
             var transport = OrderSearchWorkerConfiguration.transport(node.endpoint(), mapper, 5000)) {
            var worker = new OrderSearchWorkerConfiguration().orderSearchMaterializer(transport,
                    new OrderSearchProjectionReader(origins), mapper);
            node.start();
            node.close();
            long id = tx.execute(status -> {
                var saved = create();
                assign(saved, "Maison-A");
                return saved.getId();
            });
            var first = original(0);
            assertThatThrownBy(() -> worker.project(first)).isInstanceOf(RetryableInboxException.class);
            assertThat(count("orders")).isOne();
            assertThat(count("outbox_events")).isOne();
            var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
            beans.addBean("access", (OrderSearchAccess) (bearer, kind, scope, number) -> {
                if (!tenant.equals(scope.getTenantId()) || !"Maison-A".equals(scope.getMaisonId())) {
                    throw new com.deepcommerce.platform.error.DcException(com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN);
                }
                return () -> new OrderSearchAccess.Revision(id, version, version == 0 ? "DRAFT" : "PAID", "WEB");
            });
            var endpoint = new OrderSearchReadEndpoint(beans.getBeanProvider(OrderSearchAccess.class), origins, transport, mapper);
            var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(endpoint).build();
            String payload = """
                    {"kind":"CUSTOMER","tenant":"tenant-A","maison":"Maison-A","market":"CN",
                     "sellingEntity":"Seller-A","orderNo":"SYNTHETIC"}
                    """;
            java.util.function.Function<String, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>
                    lookup = body -> post("/api/v1/orders/search").header("Authorization", "Bearer fixture")
                            .contentType("application/json").content(body);
            mvc.perform(lookup.apply(payload)).andExpect(status().isServiceUnavailable());
            node.start();
            assertThat(worker.project(original(0))).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.DUPLICATE);
            mvc.perform(lookup.apply(payload)).andExpect(status().isOk());
            node.close();
            version = 1;
            tx.executeWithoutResult(status -> {
                var order = em.find(Order.class, id);
                order.setStatus("PAID");
                listener.requestProjection(order);
            });
            assertThat(count("outbox_events")).isEqualTo(2);
            assertThatThrownBy(() -> worker.project(original(1))).isInstanceOf(RetryableInboxException.class);
            node.start();
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.DUPLICATE);
            mvc.perform(lookup.apply(payload)).andExpect(status().isServiceUnavailable());
            assertThat(worker.project(original(1))).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
            assertThat(worker.project(first)).isEqualTo(ElasticsearchOrderProjection.Outcome.SUPERSEDED);
            mvc.perform(lookup.apply(payload.replace("tenant-A", "tenant-B"))).andExpect(status().isForbidden());
            mvc.perform(lookup.apply(payload.replace("Maison-A", "Maison-B"))).andExpect(status().isForbidden());
            var result = mvc.perform(lookup.apply(payload)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(result.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(mapper.readTree(result.getContentAsString())).isEqualTo(mapper.readTree("""
                    {"orderNo":"SYNTHETIC","status":"PAID","channel":"WEB","version":1}
                    """));
        }
    }

    private Order create() {
        return create("SYNTHETIC");
    }

    private Order create(String number) {
        var order = new Order();
        order.setOrderNo(number);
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
        @Bean OrderSearchProjectionOrigin origins(EntityManager em, JdbcTemplate jdbc, ObjectMapper mapper) {
            return new OrderSearchProjectionOrigin(em, jdbc, mapper);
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
