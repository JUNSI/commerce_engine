package com.deepcommerce.platform.messaging.config;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.HashMap;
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
        return delayQueue(retryQueueName(1), RETRY_1_TTL_MS, retryRoutingKey(1));
    }

    @Bean
    public Queue retryQueue2() {
        return delayQueue(retryQueueName(2), RETRY_2_TTL_MS, retryRoutingKey(2));
    }

    @Bean
    public Queue retryQueue3() {
        return delayQueue(retryQueueName(3), RETRY_3_TTL_MS, retryRoutingKey(3));
    }

    @Bean(name = "retryDlqQueue")
    public Queue dlqQueue() {
        return QueueBuilder.durable(dlqName()).build();
    }

    @Bean(name = "retryDlqBinding")
    public Binding dlqBinding(@Qualifier("dlxExchange") TopicExchange exchange) {
        return BindingBuilder.bind(dlqQueue()).to(exchange).with(dlqRoutingKey());
    }

    private Queue delayQueue(String name, long ttlMs, String dlxRoutingKey) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-message-ttl", ttlMs);
        args.put("x-dead-letter-exchange", DOMAIN_EVENTS_EXCHANGE);
        args.put("x-dead-letter-routing-key", dlxRoutingKey);
        return QueueBuilder.durable(name).withArguments(args).build();
    }

    private String retryQueueName(int level) {
        return "retry." + serviceName + "." + level;
    }

    private String retryRoutingKey(int level) {
        return serviceName + ".retry." + level;
    }

    private String dlqName() {
        return "dlx." + serviceName;
    }

    private String dlqRoutingKey() {
        return "dlx." + serviceName;
    }
}
