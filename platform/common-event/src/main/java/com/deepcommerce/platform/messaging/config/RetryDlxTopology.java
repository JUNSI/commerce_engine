package com.deepcommerce.platform.messaging.config;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Map;

/**
 * Standard retry + DLQ topology for every service.
 *
 * <p>Creates 3 retry queues with TTL backoff and one DLQ per service:
 * <ul>
 *   <li>retry.{svc}.1 — TTL 5s</li>
 *   <li>retry.{svc}.2 — TTL 30s</li>
 *   <li>retry.{svc}.3 — TTL 2min (+ jitter applied by publisher)</li>
 *   <li>dlx.{svc} — final dead-letter queue</li>
 * </ul>
 *
 * <p>Retry queues dead-letter back to {@code domain.events} so consumers
 * can re-consume with a distinct routing key.
 */
@Configuration
@Import(DomainDlxExchangeConfiguration.class)
public class RetryDlxTopology {

    public static final String DOMAIN_EVENTS_EXCHANGE = "domain.events";
    public static final String DLX_EXCHANGE = DomainDlxExchangeConfiguration.DLX_EXCHANGE;

    public static final long RETRY_1_TTL_MS = 5_000L;
    public static final long RETRY_2_TTL_MS = 30_000L;
    public static final long RETRY_3_TTL_MS = 120_000L;

    @Value("${spring.application.name}")
    private String serviceName;

    @Bean
    public TopicExchange domainEventsExchange() {
        return ExchangeBuilder.topicExchange(DOMAIN_EVENTS_EXCHANGE).durable(true).build();
    }

    @Bean
    public Queue retryQueue1() {
        return retryQueueFor(serviceName, 1);
    }

    @Bean
    public Queue retryQueue2() {
        return retryQueueFor(serviceName, 2);
    }

    @Bean
    public Queue retryQueue3() {
        return retryQueueFor(serviceName, 3);
    }

    @Bean
    public Queue dlqQueue() {
        return QueueBuilder.durable(dlqName()).build();
    }

    @Bean
    public Binding dlqBinding(@Qualifier("dlxExchange") TopicExchange exchange) {
        return BindingBuilder.bind(dlqQueue()).to(exchange).with(dlqRoutingKey());
    }

    /** Reuse the exact existing delay mechanism with an explicit consumer-specific routing namespace. */
    public static Queue retryQueueFor(String namespace, int level) {
        return retryQueueBuilder(namespace, level).build();
    }

    /** The source retains expired messages until the target confirms delivery. */
    public static Queue quorumRetryQueueFor(String namespace, int level) {
        return retryQueueBuilder(namespace, level).quorum()
                .withArgument("x-overflow", "reject-publish")
                .withArgument("x-dead-letter-strategy", "at-least-once")
                .build();
    }

    private static QueueBuilder retryQueueBuilder(String namespace, int level) {
        if (namespace == null || !namespace.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("Canonical retry namespace required");
        }
        long ttl = switch (level) { case 1 -> RETRY_1_TTL_MS; case 2 -> RETRY_2_TTL_MS; case 3 -> RETRY_3_TTL_MS;
            default -> throw new IllegalArgumentException("Retry level must be 1..3"); };
        return QueueBuilder.durable("retry." + namespace + "." + level).withArguments(Map.of(
                "x-message-ttl", ttl, "x-dead-letter-exchange", DOMAIN_EVENTS_EXCHANGE,
                "x-dead-letter-routing-key", namespace + ".retry." + level));
    }

    private String dlqName() {
        return "dlx." + serviceName;
    }

    private String dlqRoutingKey() {
        return "dlx." + serviceName;
    }
}
