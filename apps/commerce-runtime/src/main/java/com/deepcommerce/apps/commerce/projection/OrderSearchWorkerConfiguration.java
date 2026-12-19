package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.deepcommerce.platform.consumer.ConfirmedRabbitDelivery;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

import java.net.URI;
import java.time.Duration;

/** Private opt-in Worker materialization. API acceptance and ordinary Worker boot have no search dependency. */
@Configuration(proxyBeanMethods=false)
@Profile("commerce-worker")
@ConditionalOnProperty(name="ce.order-search.enabled", havingValue="true")
public class OrderSearchWorkerConfiguration {
    public static final String QUEUE = "commerce.order.search.materialize.v1";
    public static final String RETRY_NAMESPACE = "commerce-order-search";

    @Bean
    Declarables orderSearchTopology() {
        var queue = QueueBuilder.durable(QUEUE).build();
        var dlq = QueueBuilder.durable("dlx." + RETRY_NAMESPACE).build();
        return new Declarables(queue, dlq,
                retryQueue(1),
                retryQueue(2),
                retryQueue(3),
                new Binding(QUEUE, Binding.DestinationType.QUEUE, "domain.events", OrderProjectionSnapshot.ROUTING_KEY, null),
                new Binding(QUEUE, Binding.DestinationType.QUEUE, "domain.events", RETRY_NAMESPACE + ".retry.*", null),
                new Binding(dlq.getName(), Binding.DestinationType.QUEUE, RetryDlxTopology.DLX_EXCHANGE, "dlx." + RETRY_NAMESPACE, null));
    }

    private Queue retryQueue(int level) {
        long ttl = switch (level) {
            case 1 -> RetryDlxTopology.RETRY_1_TTL_MS;
            case 2 -> RetryDlxTopology.RETRY_2_TTL_MS;
            case 3 -> RetryDlxTopology.RETRY_3_TTL_MS;
            default -> throw new IllegalArgumentException("Unknown retry level");
        };
        return QueueBuilder.durable("retry." + RETRY_NAMESPACE + "." + level).quorum()
                .withArgument("x-overflow", "reject-publish")
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .withArgument("x-message-ttl", ttl)
                .withArgument("x-dead-letter-exchange", RetryDlxTopology.DOMAIN_EVENTS_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", RETRY_NAMESPACE + ".retry." + level).build();
    }

    @Bean(destroyMethod="close")
    RestClientTransport orderSearchTransport(@Value("${ce.order-search.endpoint}") String endpoint, ObjectMapper mapper,
            @Value("${ce.order-search.timeout-ms:2000}") int timeout) {
        return transport(endpoint, mapper, timeout);
    }

    static RestClientTransport transport(String endpoint, ObjectMapper mapper, int timeout) {
        var uri = URI.create(endpoint);
        if (uri.getHost() == null || !("https".equals(uri.getScheme())
                || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())))
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/")) || timeout < 100 || timeout > 10000) {
            throw new IllegalArgumentException("Explicit search base endpoint and bounded timeout are required");
        }
        var client = RestClient.builder(HttpHost.create(uri.toString())).setRequestConfigCallback(config ->
                config.setConnectTimeout(timeout).setSocketTimeout(timeout).setConnectionRequestTimeout(timeout)).build();
        return new RestClientTransport(client, new JacksonJsonpMapper(mapper));
    }

    @Bean
    ElasticsearchOrderProjection orderSearchMaterializer(RestClientTransport transport, OrderSearchProjectionReader reader, ObjectMapper mapper) {
        return new ElasticsearchOrderProjection(new ElasticsearchClient(transport), reader, mapper);
    }

    @Bean(initMethod="start", destroyMethod="stop")
    SimpleMessageListenerContainer orderSearchConsumer(ConnectionFactory connectionFactory, RabbitTemplate publisher,
            ElasticsearchOrderProjection materializer, RabbitAdmin commerceTopology, Declarables orderSearchTopology) {
        // Use the same owner RabbitAdmin and its fail-fast declarations, never replace broker resources.
        commerceTopology.initialize();
        var container = new SimpleMessageListenerContainer(connectionFactory);
        container.setQueueNames(QUEUE);
        container.setAutoDeclare(false);
        container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        container.setPrefetchCount(1);
        container.setDefaultRequeueRejected(true);
        container.setMessageListener(new ConfirmedRabbitDelivery(publisher, RETRY_NAMESPACE,
                "commerce-order-search-v1", OrderProjectionSnapshot.EVENT_TYPE,
                event -> materializer.project(event), Duration.ofSeconds(5)));
        return container;
    }
}
