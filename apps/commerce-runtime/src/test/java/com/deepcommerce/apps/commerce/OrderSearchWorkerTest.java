package com.deepcommerce.apps.commerce;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.VersionType;
import co.elastic.clients.elasticsearch.core.IndexRequest;
import co.elastic.clients.elasticsearch.indices.TranslogDurability;
import co.elastic.clients.json.JsonData;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.deepcommerce.apps.commerce.acceptance.OrderAcceptanceCommand;
import com.deepcommerce.apps.commerce.identity.*;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.apps.commerce.projection.*;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.*;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.*;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.*;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.*;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import static org.assertj.core.api.Assertions.*;

/** Actual CE acceptance -> broker -> pinned Elasticsearch. No mock search/provider result stands in for materialization. */
@Testcontainers
class OrderSearchWorkerTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("order_search_worker");
    @Container static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");
    @Container static final GenericContainer<?> search = new GenericContainer<>("elasticsearch:8.11.0")
            .withEnv("discovery.type","single-node").withEnv("xpack.security.enabled","false")
            .withEnv("node.store.allow_mmap","false").withEnv("ES_JAVA_OPTS","-Xms512m -Xmx512m")
            .withExposedPorts(9200).waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));
    private static final TransactionScope A = scope("search-tenant-A");
    private static final TransactionScope B = scope("search-tenant-B");
    private static final TransactionScope OTHER_MAISON = new TransactionScope(A.tenantId(),
            new MaisonId("search-other-maison"), A.marketId(), A.sellingLegalEntityId());
    private static final String ISSUER="https://order-search-fixture.example.invalid";
    private static final String REPLAY_OPERATOR = "approved-search-recovery-fixture";
    private static final String ALTERNATE_AUDIENCE = "search-fixture-other-service";
    private static RSAKey key;
    static RestClientTransport probeTransport;
    static ElasticsearchClient probe;
    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    final List<byte[]> deliveries = new CopyOnWriteArrayList<>();
    final AtomicInteger completed = new AtomicInteger();
    final AtomicReference<Exception> deliveryFailure = new AtomicReference<>();
    final AtomicInteger factsCalled = new AtomicInteger();
    final AtomicBoolean refuseFacts = new AtomicBoolean();
    boolean paused;
    String vhost;
    JdbcTemplate jdbc;

    @BeforeAll static void clients() throws Exception {
        var brokerConfiguration = rabbit.execInContainer("rabbitmqctl", "eval",
                "application:set_env(rabbit, dead_letter_worker_publisher_confirm_timeout, 1000).");
        assertThat(brokerConfiguration.getExitCode()).isZero();
        key = new RSAKeyGenerator(2048).keyID("order-search-fixture").generate();
        var client=RestClient.builder(HttpHost.create(endpoint())).setRequestConfigCallback(c->c.setConnectTimeout(1000).setSocketTimeout(2000)).build();
        probeTransport = new RestClientTransport(client,new JacksonJsonpMapper(JSON));
        probe = new ElasticsearchClient(probeTransport);
    }
    @AfterAll static void closeClient() throws Exception { probeTransport.close(); }
    @BeforeEach void isolate() throws Exception {
        jdbc=new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(),mysql.getUsername(),mysql.getPassword()));
        if (jdbc.queryForList("SHOW TABLES",String.class).contains("orders")) {
            jdbc.update("DELETE FROM outbox_events"); jdbc.update("DELETE FROM order_ownership"); jdbc.update("DELETE FROM orders");
            jdbc.update("DELETE FROM consumed_events"); jdbc.update("DELETE FROM inbox_aggregate_versions");
        }
        if (probe.indices().exists(r->r.index(ElasticsearchOrderProjection.INDEX)).value()) {
            probe.indices().delete(r->r.index(ElasticsearchOrderProjection.INDEX));
        }
        vhost="order-search-"+UUID.randomUUID();
        assertThat(rabbit.execInContainer("rabbitmqctl","add_vhost",vhost).getExitCode()).isZero();
        assertThat(rabbit.execInContainer("rabbitmqctl","set_permissions","-p",vhost,rabbit.getAdminUsername(),".*",".*",".*").getExitCode()).isZero();
    }
    @AfterEach void cleanup() {
        if (paused) { search.getDockerClient().unpauseContainerCmd(search.getContainerId()).exec(); paused=false; }
        Collections.reverse(contexts);
        for (var context:contexts) context.close();
        TraceContext.clear();
        assertThat(deliveryFailure.get()).as("Real delivery frame failure").isNull();
    }

    @Test void realSearchTimeoutDoesNotRejectAcceptedOrderAndPrivateRetryRecoversTheOriginalBody() throws Exception {
        search.getDockerClient().pauseContainerCmd(search.getContainerId()).exec(); paused=true;
        var api=start(false); var worker=start(true);
        var admin=worker.getBean(RabbitAdmin.class);
        String retryQueue = "retry." + OrderSearchWorkerConfiguration.RETRY_NAMESPACE + ".1";
        var retryBinding = new Binding(OrderSearchWorkerConfiguration.QUEUE, Binding.DestinationType.QUEUE,
                "domain.events", OrderSearchWorkerConfiguration.RETRY_NAMESPACE + ".retry.*", null);
        admin.removeBinding(retryBinding);
        String other="other-consumer-"+UUID.randomUUID();
        admin.declareQueue(QueueBuilder.durable(other).build());
        admin.declareBinding(new Binding(other,Binding.DestinationType.QUEUE,"domain.events","commerce.retry.*",null));
        var accepted=accept(api,A);
        refuseFacts.set(true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id=?",Integer.class,accepted.orderId())).isEqualTo(1);
        await(() -> ready(admin, retryQueue) > 0, 20);
        await(() -> pendingDeadLetters(retryQueue) == 1, 15);
        assertThat(ready(admin, OrderSearchWorkerConfiguration.QUEUE)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events",Integer.class)).isZero();
        assertThat(ready(admin,"retry.commerce.1")).isZero();
        assertThat(ready(admin,other)).isZero();
        search.getDockerClient().unpauseContainerCmd(search.getContainerId()).exec(); paused=false;
        admin.declareBinding(retryBinding);
        await(()->recoveringDocumentExists(A,accepted.orderId()),25);
        await(()->completed.get()>=2,10);
        var doc=document(A,accepted.orderId());
        await(() -> pendingDeadLetters(retryQueue) == 0, 10);
        assertThat(doc.get("tenantId").asText()).isEqualTo(A.tenantId().value());
        assertThat(doc.get("orderId").asLong()).isEqualTo(accepted.orderId());
        assertThat(doc.get("version").asLong()).isEqualTo(accepted.version());
        assertThat(doc.get("projectionEventId").asText()).isEqualTo(accepted.projectionEventId());
        assertThat(doc.get("totalAmount").decimalValue()).isEqualByComparingTo("12.34");
        assertThat(factsCalled.get()).isEqualTo(1);
        assertThat(deliveries.size()).isGreaterThanOrEqualTo(2);
        for (byte[] body:deliveries) assertThat(body).isEqualTo(deliveries.get(0));
        await(()->searchable(accepted.orderId(),A),10);
        assertThat(ready(admin,other)).isZero();
        stopConsumer(worker);
        assertThat(ready(admin,OrderSearchWorkerConfiguration.QUEUE)).isZero();
        assertThat(ready(admin,"dlx."+OrderSearchWorkerConfiguration.RETRY_NAMESPACE)).isZero();
        for(int level=1;level<=3;level++) assertThat(ready(admin,"retry."+OrderSearchWorkerConfiguration.RETRY_NAMESPACE+"."+level)).isZero();
        assertThat(worker.getBean(ElasticsearchOrderProjection.class).project(event(api,accepted.projectionEventId())))
                .isEqualTo(ElasticsearchOrderProjection.Outcome.DUPLICATE);
    }

    @Test
    void operatorReplaysOriginalEventAfterRealRetryExhaustion() throws Exception {
        String retryPattern = "^retry\\." + OrderSearchWorkerConfiguration.RETRY_NAMESPACE + "\\.[123]$";
        var policy = rabbit.execInContainer("rabbitmqctl", "set_policy", "-p", vhost, "--apply-to", "quorum_queues",
                "fixture-short-retry", retryPattern, "{\"message-ttl\":1500}");
        assertThat(policy.getExitCode()).as(policy.getStderr()).isZero();
        var api = start(false, true);
        var publisher = api.getBean(RabbitTemplate.class);
        assertThat(publisher.getConnectionFactory().isPublisherConfirms()).isTrue();
        assertThat(publisher.getConnectionFactory().isPublisherReturns()).isTrue();
        var replay = api.getBean(OrderSearchReplayCommand.class);
        var operator = caller(api, A.tenantId(), REPLAY_OPERATOR);
        var accepted = accept(api, A);
        String id = accepted.projectionEventId();
        assertThatThrownBy(() -> replay.replay(operator, A, id))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
        assertThatThrownBy(() -> replay.replay(caller(api, A.tenantId()), A, id))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> replay.replay(caller(api, A.tenantId(), REPLAY_OPERATOR, ALTERNATE_AUDIENCE), A, id))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> replay.replay(caller(api, B.tenantId(), REPLAY_OPERATOR), B, id))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> replay.replay(operator, OTHER_MAISON, id))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> replay.replay(operator, A, id + " "))
                .isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> new TransactionTemplate(api.getBean(PlatformTransactionManager.class))
                .executeWithoutResult(status -> replay.replay(operator, A, id)))
                .isInstanceOf(IllegalStateException.class);

        search.getDockerClient().pauseContainerCmd(search.getContainerId()).exec();
        paused = true;
        var worker = start(true);
        var admin = worker.getBean(RabbitAdmin.class);
        String deadLetters = "dlx." + OrderSearchWorkerConfiguration.RETRY_NAMESPACE;
        await(() -> ready(admin, deadLetters) == 1, 35);
        await(() -> completed.get() >= 4, 10);
        var published = api.getBean(OutboxEventRepository.class).findByEventId(id).orElseThrow().getProcessedAt();
        assertThat(published).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id=?", Integer.class, accepted.orderId())).isEqualTo(1);
        refuseFacts.set(true);

        stopConsumer(worker);
        admin.deleteQueue(OrderSearchWorkerConfiguration.QUEUE);
        assertThat(admin.getQueueInfo(OrderSearchWorkerConfiguration.QUEUE)).isNull();
        assertThatThrownBy(() -> replay.replay(operator, A, id))
                .isInstanceOfSatisfying(DcException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                    assertThat(failure.isRetryable()).isTrue();
                });
        assertThat(ready(admin, deadLetters)).isEqualTo(1);
        search.getDockerClient().unpauseContainerCmd(search.getContainerId()).exec();
        paused = false;
        admin.initialize();
        assertThat(admin.getQueueInfo(OrderSearchWorkerConfiguration.QUEUE)).isNotNull();
        worker.getBean("orderSearchConsumer", SimpleMessageListenerContainer.class).start();

        assertThat(replay.replay(operator, A, id)).isEqualTo(id);
        await(() -> recoveringDocumentExists(A, accepted.orderId()), 25);
        await(() -> completed.get() >= 5, 10);
        assertThat(document(A, accepted.orderId()).get("projectionEventId").asText()).isEqualTo(id);
        assertThat(deliveries).hasSize(5);
        for (byte[] body : deliveries) {
            assertThat(body).isEqualTo(deliveries.get(0));
        }
        assertThat(ready(admin, deadLetters)).isEqualTo(1);
        assertThat(api.getBean(OutboxEventRepository.class).findByEventId(id).orElseThrow().getProcessedAt()).isEqualTo(published);
        assertThat(factsCalled.get()).isEqualTo(1);
    }

    @Test
    void missingEnabledReplayGrantsLeaveOrderAcceptanceAvailable() {
        var api = start(false, false, "--ce.order-search.replay.enabled=true");
        var accepted = accept(api, A);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id=?", Integer.class, accepted.orderId())).isEqualTo(1);
        assertThatThrownBy(() -> api.getBean(OrderSearchReplayCommand.class)
                .replay(caller(api, A.tenantId(), REPLAY_OPERATOR), A, accepted.projectionEventId()))
                .isInstanceOfSatisfying(DcException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                    assertThat(failure.isRetryable()).isTrue();
                });
    }

    @Test
    void existingAsyncTranslogDoesNotQualifyAsDurableAcknowledgement() throws Exception {
        var api = start(false);
        var worker = start(true);
        stopConsumer(worker);
        var materializer = worker.getBean(ElasticsearchOrderProjection.class);
        var first = accept(api, A);
        assertThat(materializer.project(event(api, first.projectionEventId()))).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
        var created = probe.indices().getSettings(request -> request.index(ElasticsearchOrderProjection.INDEX))
                .get(ElasticsearchOrderProjection.INDEX).settings().index();
        assertThat(created.translog().durability()).isEqualTo(TranslogDurability.Request);

        var updated = probe.indices().putSettings(request -> request.index(ElasticsearchOrderProjection.INDEX)
                .settings(settings -> settings.translog(translog -> translog.durability(TranslogDurability.Async))));
        assertThat(updated.acknowledged()).isTrue();
        var second = accept(api, A);
        var secondEvent = event(api, second.projectionEventId());
        assertThatThrownBy(() -> materializer.project(secondEvent))
                .isInstanceOf(InboxReconciliationRequiredException.class)
                .hasMessage("Private order index requires request translog durability");
        assertThat(documentExists(A, first.orderId())).isTrue();
        assertThat(documentExists(A, second.orderId())).isFalse();

        probe.indices().putSettings(request -> request.index(ElasticsearchOrderProjection.INDEX)
                .settings(settings -> settings.translog(translog -> translog.durability(TranslogDurability.Request))));
        assertThat(materializer.project(secondEvent)).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
    }

    @Test void strictExternalVersionIsIdempotentConcurrentAndNeverLetsAnOlderSnapshotOverwriteNewer() throws Exception {
        var api=start(false); var worker=start(true); stopConsumer(worker);
        var independentWorker=start(true); stopConsumer(independentWorker);
        var accepted=accept(api,A); var original=event(api,accepted.projectionEventId());
        var sink=worker.getBean(ElasticsearchOrderProjection.class);
        var independentSink=independentWorker.getBean(ElasticsearchOrderProjection.class);
        assertThat(sink.project(original)).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
        var newer=pinNewer(api,accepted.orderId(),A,new BigDecimal("20.00"));
        refuseFacts.set(true);
        var pool=Executors.newFixedThreadPool(2); var start=new CountDownLatch(1);
        try {
            var first=pool.submit(()->{start.await();return sink.project(newer);});
            var second=pool.submit(()->{start.await();return independentSink.project(newer);});
            start.countDown();
            assertThat(List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(ElasticsearchOrderProjection.Outcome.WRITTEN,ElasticsearchOrderProjection.Outcome.DUPLICATE);
        } finally { pool.shutdownNow(); }
        assertThat(sink.project(original)).isEqualTo(ElasticsearchOrderProjection.Outcome.SUPERSEDED);
        assertThat(sink.project(newer)).isEqualTo(ElasticsearchOrderProjection.Outcome.DUPLICATE);
        var stored=probe.get(r->r.index(ElasticsearchOrderProjection.INDEX).id(docId(A,accepted.orderId())),JsonData.class);
        assertThat(stored.version()).isEqualTo(Long.parseLong(newer.getExtension("aggregateversion").toString()));
        assertThat(document(A,accepted.orderId()).get("totalAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(document(A,accepted.orderId()).get("projectionEventId").asText()).isEqualTo(newer.getId());
    }

    @Test void realRemoteWriteThenChannelCrashBeforeAckRedeliversSafelyWithoutAnotherVersion() throws Exception {
        var api=start(false); var worker=start(true); stopConsumer(worker);
        var accepted=accept(api,A); var admin=worker.getBean(RabbitAdmin.class);
        await(()->ready(admin,OrderSearchWorkerConfiguration.QUEUE)==1,10);
        try(var connection=nativeFactory().newConnection();var channel=connection.createChannel()) {
            var stored=channel.basicGet(OrderSearchWorkerConfiguration.QUEUE,false);
            assertThat(stored).isNotNull();
            var envelope=EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).deserialize(stored.getBody());
            assertThat(envelope.getId()).isEqualTo(accepted.projectionEventId());
            assertThat(worker.getBean(ElasticsearchOrderProjection.class).project(envelope)).isEqualTo(ElasticsearchOrderProjection.Outcome.WRITTEN);
            // The actual channel closes with its source delivery still unacknowledged.
        }
        await(()->ready(admin,OrderSearchWorkerConfiguration.QUEUE)==1,10);
        worker.getBean("orderSearchConsumer",SimpleMessageListenerContainer.class).start();
        await(()->completed.get()>=1,10);
        stopConsumer(worker);
        assertThat(ready(admin,OrderSearchWorkerConfiguration.QUEUE)).isZero();
        assertThat(probe.get(r->r.index(ElasticsearchOrderProjection.INDEX).id(docId(A,accepted.orderId())),JsonData.class).version())
                .isEqualTo(accepted.version());
        assertThat(document(A,accepted.orderId()).get("projectionEventId").asText()).isEqualTo(accepted.projectionEventId());
    }

    @Test void tenantIdentityIsQualifiedAndForgedBrokerPayloadCannotModifyTheStoredProjection() throws Exception {
        var api=start(false); var worker=start(true);
        var first=accept(api,A); var second=accept(api,B);
        await(() -> recoveringDocumentExists(A, first.orderId()) && recoveringDocumentExists(B, second.orderId()), 15);
        assertThat(document(A,first.orderId()).get("tenantId").asText()).isEqualTo(A.tenantId().value());
        assertThat(document(B,second.orderId()).get("tenantId").asText()).isEqualTo(B.tenantId().value());
        assertThat(ElasticsearchOrderProjection.documentId(A.tenantId().value(),first.orderId()))
                .isNotEqualTo(ElasticsearchOrderProjection.documentId(B.tenantId().value(),first.orderId()));
        var forged=CloudEventBuilder.from(event(api,first.projectionEventId())).withExtension("tenantid",B.tenantId().value()).build();
        send(worker,forged);
        var rejected=worker.getBean(RabbitTemplate.class).receive("dlx."+OrderSearchWorkerConfiguration.RETRY_NAMESPACE,10000);
        assertThat(rejected).isNotNull();
        assertThat((Object)rejected.getMessageProperties().getHeader(InboxRabbitListener.DISPOSITION_HEADER)).isEqualTo("invalid");
        assertThat(document(A,first.orderId()).get("totalAmount").decimalValue()).isEqualByComparingTo("12.34");
        assertThat(probe.get(r->r.index(ElasticsearchOrderProjection.INDEX).id(docId(B,first.orderId())),JsonData.class).found()).isFalse();
    }

    @Test void incompatibleIndexIsNotReplacedAndUnverifiableHigherVersionNeverCountsAsSuccess() throws Exception {
        probe.indices().create(r->r.index(ElasticsearchOrderProjection.INDEX).withJson(new StringReader("{\"mappings\":{\"dynamic\":\"false\",\"properties\":{\"tenantId\":{\"type\":\"text\"}}}}")));
        var api=start(false); var worker=start(true);
        var accepted=accept(api,A);
        var rejected=worker.getBean(RabbitTemplate.class).receive("dlx."+OrderSearchWorkerConfiguration.RETRY_NAMESPACE,10000);
        assertThat(rejected).isNotNull();
        assertThat((Object)rejected.getMessageProperties().getHeader(InboxRabbitListener.FAILURE_HEADER)).isEqualTo("reconciliation-required");
        assertThat(probe.indices().getMapping(r->r.index(ElasticsearchOrderProjection.INDEX)).get(ElasticsearchOrderProjection.INDEX)
                .mappings().properties().get("tenantId").isText()).isTrue();
        stopConsumer(worker);
        // Repairing this disposable fixture is explicit operator action, never production sink behavior.
        probe.indices().delete(r->r.index(ElasticsearchOrderProjection.INDEX));
        var original=event(api,accepted.projectionEventId());
        var sink=worker.getBean(ElasticsearchOrderProjection.class);
        sink.project(original);
        var corrupted=(com.fasterxml.jackson.databind.node.ObjectNode)document(A,accepted.orderId());
        corrupted.put("projectionEventId",accepted.projectionEventId()+" ");
        probe.index(new IndexRequest.Builder<JsonData>().index(ElasticsearchOrderProjection.INDEX).id(docId(A,accepted.orderId()))
                .version(99L).versionType(VersionType.External).document(JsonData.fromJson(corrupted.toString())).build());
        assertThatThrownBy(()->sink.project(original)).isInstanceOf(InboxReconciliationRequiredException.class);
        assertThat(probe.get(r->r.index(ElasticsearchOrderProjection.INDEX).id(docId(A,accepted.orderId())),JsonData.class).version()).isEqualTo(99L);
    }

    @Test void externalProjectionRefusesAnAmbientDatabaseTransaction() {
        var api=start(false); var worker=start(true); stopConsumer(worker);
        var accepted=accept(api,A);
        var envelope=event(api,accepted.projectionEventId());
        assertThatThrownBy(() -> api.getBean(OrderSearchReplayCommand.class)
                .replay(caller(api, A.tenantId(), REPLAY_OPERATOR), A, accepted.projectionEventId()))
                .isInstanceOfSatisfying(DcException.class, failure -> {
                    assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                    assertThat(failure.isRetryable()).isTrue();
                });
        assertThatThrownBy(()->new TransactionTemplate(worker.getBean(PlatformTransactionManager.class)).executeWithoutResult(status->
                worker.getBean(ElasticsearchOrderProjection.class).project(envelope)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside database transactions");
        assertThat(documentExists(A,accepted.orderId())).isFalse();
    }

    private ConfigurableApplicationContext start(boolean worker) {
        return start(worker, false);
    }

    private ConfigurableApplicationContext start(boolean worker, boolean allowReplay, String... overrides) {
        var app=CommerceRuntimeApplication.application();
        app.addInitializers(context->{
            if (!worker) {
                var bindings=new CommerceIdentitySource.Snapshot(List.of(
                        new CommerceIdentitySource.Binding(A.tenantId(),Kind.SERVICE,ISSUER,A.tenantId().value(),new JWKSet(key.toPublicJWK())),
                        new CommerceIdentitySource.Binding(B.tenantId(),Kind.SERVICE,ISSUER,B.tenantId().value(),new JWKSet(key.toPublicJWK())),
                        new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, ALTERNATE_AUDIENCE, new JWKSet(key.toPublicJWK()))));
                context.getBeanFactory().registerSingleton("verifiedSearchFixtureIdentities",new CommerceIdentitySource(){
                    @Override public Optional<Snapshot> activeSnapshot(){return Optional.of(bindings);}
                    @Override public TokenStatus status(Binding binding,String authorization,String subject){return TokenStatus.ACTIVE;}
                });
                context.getBeanFactory().registerSingleton("approvedSearchAssignments",(SellingScopeAssignments)()->
                        Optional.of(new SellingScopeAssignments.Snapshot(Set.of(A,B))));
                context.getBeanFactory().registerSingleton("approvedSearchFacts",(OutboxCreationFactsProvider)(aggregate,id)->{
                    factsCalled.incrementAndGet();
                    if(refuseFacts.get())throw new IllegalStateException("Replay must use immutable stored facts");
                    if(!aggregate.equals("order"))throw new IllegalArgumentException("Wrong fixture aggregate");
                    var orders=context.getBeanFactory().getBean(OrderRepository.class);
                    var order=orders.findById(Long.parseLong(id)).orElseThrow();
                    String tenant=context.getBeanFactory().getBean(JdbcTemplate.class).queryForObject(
                            "SELECT tenant_id FROM order_ownership WHERE order_id=?",String.class,order.getId());
                    return new OutboxCreationFacts(tenant,"commerce",order.getVersion(),"search-fixture-origin","explicit-approved-search-fixture-release",
                            null,order.getChannel(),null,order.getOrderNo());
                });
            } else context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor(){
                @Override public Object postProcessBeforeInitialization(Object bean,String name){
                    if(name.equals("orderSearchConsumer")&&bean instanceof SimpleMessageListenerContainer container){
                        var delegate=(ChannelAwareMessageListener)container.getMessageListener();
                        container.setMessageListener((ChannelAwareMessageListener)(message,channel)->{
                            deliveries.add(message.getBody().clone());
                            try{delegate.onMessage(message,channel);completed.incrementAndGet();}
                            catch(Exception failure){deliveryFailure.set(failure);throw failure;}
                        });
                    }
                    return bean;
                }
            });
        });
        var arguments = new ArrayList<>(List.of("--CE_COMMERCE_ROLE="+(worker?"commerce-worker":"commerce-api"),"--server.port=0","--server.address=127.0.0.1",
                "--spring.datasource.url="+mysql.getJdbcUrl(),"--spring.datasource.username="+mysql.getUsername(),"--spring.datasource.password="+mysql.getPassword(),
                "--spring.rabbitmq.host="+rabbit.getHost(),"--spring.rabbitmq.port="+rabbit.getAmqpPort(),"--spring.rabbitmq.username="+rabbit.getAdminUsername(),
                "--spring.rabbitmq.password="+rabbit.getAdminPassword(),"--spring.rabbitmq.virtual-host="+vhost,
                "--ce.order-search.enabled="+worker,"--ce.order-search.endpoint="+endpoint(),"--ce.order-search.timeout-ms=1000"));
        if (allowReplay) {
            arguments.add("--ce.order-search.replay.enabled=true");
            addReplayGrant(arguments, 0, A);
            addReplayGrant(arguments, 1, B);
            addReplayGrant(arguments, 2, OTHER_MAISON);
        }
        arguments.addAll(List.of(overrides));
        var context = app.run(arguments.toArray(String[]::new));
        contexts.add(context); return context;
    }

    private static void addReplayGrant(List<String> arguments, int index, TransactionScope scope) {
        String prefix = "--ce.order-search.replay.grants[" + index + "].";
        arguments.add(prefix + "issuer=" + ISSUER);
        arguments.add(prefix + "audience=" + scope.tenantId().value());
        arguments.add(prefix + "subject=" + REPLAY_OPERATOR);
        arguments.add(prefix + "tenant=" + scope.tenantId().value());
        arguments.add(prefix + "maison=" + scope.maisonId().value());
        arguments.add(prefix + "market=" + scope.marketId().value());
        arguments.add(prefix + "seller=" + scope.sellingLegalEntityId().value());
    }
    private OrderAcceptanceCommand.AcceptedOrder accept(ConfigurableApplicationContext api,TransactionScope scope){
        var order=new Order();order.setOrderNo("SEARCH-"+UUID.randomUUID().toString().replace("-","").substring(0,20));
        order.setStatus("DRAFT");order.setChannel("WEB");order.setGuest(false);order.setDraftOrder(true);
        order.setTotalAmount(new BigDecimal("12.34"));order.setCurrency("CNY");
        return api.getBean(OrderAcceptanceCommand.class).acceptOrder(caller(api,scope.tenantId()),scope,order);
    }
    private CommerceIdentityVerifier.Caller caller(ConfigurableApplicationContext api,TenantId tenant){
        return caller(api, tenant, "verified-search-fixture-service");
    }

    private CommerceIdentityVerifier.Caller caller(ConfigurableApplicationContext api, TenantId tenant, String subject) {
        return caller(api, tenant, subject, tenant.value());
    }

    private CommerceIdentityVerifier.Caller caller(ConfigurableApplicationContext api, TenantId tenant, String subject, String audience) {
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(audience).subject(subject).jwtID(UUID.randomUUID().toString())
                .expirationTime(Date.from(Instant.now().plusSeconds(120))).build());
        try{jwt.sign(new RSASSASigner(key));}catch(JOSEException failure){throw new AssertionError(failure);}
        return api.getBean(CommerceIdentityVerifier.class).authenticate("Bearer "+jwt.serialize(),tenant,Kind.SERVICE);
    }
    private CloudEvent pinNewer(ConfigurableApplicationContext api,long id,TransactionScope scope,BigDecimal amount){
        return new TransactionTemplate(api.getBean(PlatformTransactionManager.class)).execute(status->{
            var orders=api.getBean(OrderRepository.class);
            var owned=api.getBean(OrderOwnershipRepository.class).findOwnedOrder(id,scope).orElseThrow();
            owned.setTotalAmount(amount);orders.flush();
            var snapshot=OrderSearchProjection.capture(owned,scope);
            try{
                var event=api.getBean(OutboxWriter.class).append(api.getBean(OutboxCreationFactsProvider.class).forAggregate("order",Long.toString(id)),
                        "order",Long.toString(id),OrderSearchProjection.EVENT_TYPE,api.getBean(ObjectMapper.class).writeValueAsString(snapshot),OrderSearchProjection.ROUTING_KEY);
                return CloudEventUtils.fromOutbox(event);
            }catch(java.io.IOException failure){throw new IllegalStateException(failure);}
        });
    }
    private CloudEvent event(ConfigurableApplicationContext api,String id){return CloudEventUtils.fromOutbox(api.getBean(OutboxEventRepository.class).findByEventId(id).orElseThrow());}
    private void send(ConfigurableApplicationContext worker,CloudEvent event)throws Exception{
        var correlation=new CorrelationData();
        var props=new MessageProperties();props.setContentType(JsonFormat.CONTENT_TYPE);props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);props.setMessageId(event.getId());
        worker.getBean(RabbitTemplate.class).send("domain.events",OrderSearchProjection.ROUTING_KEY,
                new Message(EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).serialize(event),props),correlation);
        assertThat(correlation.getFuture().get(10,TimeUnit.SECONDS).isAck()).isTrue();assertThat(correlation.getReturned()).isNull();
    }
    private static TransactionScope scope(String tenant){return new TransactionScope(new TenantId(tenant),new MaisonId("search-maison"),new MarketId("CN"),new SellingLegalEntityId("search-seller"));}
    private static String endpoint(){return "http://"+search.getHost()+":"+search.getMappedPort(9200);}
    private static String docId(TransactionScope scope,long id){return ElasticsearchOrderProjection.documentId(scope.tenantId().value(),id);}
    private static void stopConsumer(ConfigurableApplicationContext worker){worker.getBean("orderSearchConsumer",SimpleMessageListenerContainer.class).stop();}
    private static int ready(RabbitAdmin admin,String queue){var info=admin.getQueueInfo(queue);return info==null?0:info.getMessageCount();}
    private int pendingDeadLetters(String queue) {
        try {
            // RabbitMQ 3.12 exposes the retained count through its quorum queue info API.
            String query = """
                    Name = rabbit_misc:r(<<"%s">>, queue, <<"%s">>),
                    {ok, Queue} = rabbit_amqqueue:lookup(Name),
                    proplists:get_value(messages_dlx, rabbit_quorum_queue:info(Queue, [messages_dlx])).
                    """.formatted(vhost, queue);
            var report = rabbit.execInContainer("rabbitmqctl", "eval", query);
            assertThat(report.getExitCode()).as(report.getStderr()).isZero();
            return Integer.parseInt(report.getStdout().strip());
        } catch (IOException | InterruptedException failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new AssertionError("Could not read broker dead-letter state", failure);
        }
    }
    private JsonNode document(TransactionScope scope,long id){
        try{var response=probe.get(r->r.index(ElasticsearchOrderProjection.INDEX).id(docId(scope,id)),JsonData.class);
            return response.found()?JSON.readTree(response.source().toJson().toString()):null;
        }catch(co.elastic.clients.elasticsearch._types.ElasticsearchException failure){if(failure.status()==404)return null;throw failure;}
        catch(java.io.IOException failure){throw new IllegalStateException(failure);}
    }
    private boolean documentExists(TransactionScope scope,long id){return document(scope,id)!=null;}
    private boolean recoveringDocumentExists(TransactionScope scope, long id) {
        try {
            return documentExists(scope, id);
        } catch (co.elastic.clients.elasticsearch._types.ElasticsearchException failure) {
            if (failure.status() == 503) {
                return false;
            }
            throw failure;
        } catch (IllegalStateException failure) {
            if (failure.getCause() instanceof org.elasticsearch.client.ResponseException response
                    && response.getResponse().getStatusLine().getStatusCode() == 503) {
                return false;
            }
            throw failure;
        }
    }
    private boolean searchable(long id,TransactionScope scope){
        try{return !probe.search(r->r.index(ElasticsearchOrderProjection.INDEX).query(q->q.ids(ids->ids.values(docId(scope,id)))),JsonData.class).hits().hits().isEmpty();}
        catch(java.io.IOException failure){throw new IllegalStateException(failure);}
    }
    private com.rabbitmq.client.ConnectionFactory nativeFactory(){var f=new com.rabbitmq.client.ConnectionFactory();f.setHost(rabbit.getHost());f.setPort(rabbit.getAmqpPort());
        f.setUsername(rabbit.getAdminUsername());f.setPassword(rabbit.getAdminPassword());f.setVirtualHost(vhost);return f;}
    private static void await(BooleanSupplier check,int seconds){long deadline=System.nanoTime()+Duration.ofSeconds(seconds).toNanos();
        while(!check.getAsBoolean()&&System.nanoTime()<deadline){try{Thread.sleep(30);}catch(InterruptedException failure){Thread.currentThread().interrupt();throw new AssertionError(failure);}}
        assertThat(check.getAsBoolean()).as("condition within %s seconds",seconds).isTrue();}
}
