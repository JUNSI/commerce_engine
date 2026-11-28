package com.deepcommerce.adminbff.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DC infrastructure health probe service.
 * Checks real connectivity to DB, MQ, Redis, and all 24+ downstream services.
 */
@Slf4j
@Service
public class InfrastructureHealthService {

    private final JdbcTemplate jdbcTemplate;
    private final RabbitTemplate rabbitTemplate;
    private final StringRedisTemplate redisTemplate;
    private final WebClient.Builder webClientBuilder;

    private static final List<ServiceEndpoint> SERVICES = List.of(
        new ServiceEndpoint("order-service", "http://order-service:8081"),
        new ServiceEndpoint("payment-service", "http://payment-service:8082"),
        new ServiceEndpoint("inventory-service", "http://inventory-service:8085"),
        new ServiceEndpoint("cart-service", "http://cart-service:8088"),
        new ServiceEndpoint("catalog-service", "http://catalog-service:8083"),
        new ServiceEndpoint("customer-service", "http://customer-service:8084"),
        new ServiceEndpoint("campaign-service", "http://campaign-service:8087"),
        new ServiceEndpoint("store-service", "http://store-service:8088"),
        new ServiceEndpoint("compliance-service", "http://compliance-service:8086"),
        new ServiceEndpoint("detection-service", "http://detection-service:8087"),
        new ServiceEndpoint("care-service", "http://care-service:8091"),
        new ServiceEndpoint("fapiao-service", "http://fapiao-service:8092"),
        new ServiceEndpoint("notification-service", "http://notification-service:8093"),
        new ServiceEndpoint("delivery-service", "http://delivery-service:8094"),
        new ServiceEndpoint("address-service", "http://address-service:8095"),
        new ServiceEndpoint("subscription-service", "http://subscription-service:8096"),
        new ServiceEndpoint("referential-service", "http://referential-service:8097"),
        new ServiceEndpoint("retail-document-service", "http://retail-document-service:8098"),
        new ServiceEndpoint("configuration-service", "http://configuration-service:8099"),
        new ServiceEndpoint("import-export-service", "http://import-export-service:8100"),
        new ServiceEndpoint("scheduler-service", "http://scheduler-service:8101"),
        new ServiceEndpoint("saga-orchestrator-service", "http://saga-orchestrator-service:8102"),
        new ServiceEndpoint("auth-forwarder-service", "http://auth-forwarder-service:8103"),
        new ServiceEndpoint("admin-bff-service", "http://admin-bff-service:8104")
    );

    public InfrastructureHealthService(JdbcTemplate jdbcTemplate,
                                       ObjectProvider<RabbitTemplate> rabbitTemplateProvider,
                                       StringRedisTemplate redisTemplate,
                                       WebClient.Builder webClientBuilder) {
        this.jdbcTemplate = jdbcTemplate;
        this.rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
        this.redisTemplate = redisTemplate;
        this.webClientBuilder = webClientBuilder;
    }

    public Map<String, Object> probeAll() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("database", probeDatabase());
        result.put("rabbitmq", probeRabbitMQ());
        result.put("redis", probeRedis());
        for (ServiceEndpoint svc : SERVICES) {
            result.put(svc.name, probeService(svc.url, svc.name));
        }
        return result;
    }

    public Map<String, Object> probeServiceByName(String serviceName) {
        String normalized = serviceName;
        if (!normalized.endsWith("-service")) {
            normalized = normalized + "-service";
        }
        final String lookupName = normalized;
        return SERVICES.stream()
                .filter(s -> s.name.equals(lookupName))
                .findFirst()
                .map(s -> probeService(s.url, s.name))
                .orElseGet(() -> {
                    Map<String, Object> err = new LinkedHashMap<>();
                    err.put("status", "UNKNOWN");
                    err.put("detail", "Service not found in registry: " + serviceName);
                    err.put("responseTimeMs", 0);
                    return err;
                });
    }

    public List<String> listServiceNames() {
        return SERVICES.stream().map(s -> s.name).toList();
    }

    public Map<String, Object> probeDatabase() {
        Instant start = Instant.now();
        Map<String, Object> status = new LinkedHashMap<>();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            status.put("status", "UP");
            status.put("detail", "Connected");
        } catch (Exception e) {
            status.put("status", "DOWN");
            status.put("detail", e.getMessage());
            log.warn("Database health check failed: {}", e.getMessage());
        }
        status.put("responseTimeMs", Duration.between(start, Instant.now()).toMillis());
        return status;
    }

    public Map<String, Object> probeRabbitMQ() {
        Instant start = Instant.now();
        Map<String, Object> status = new LinkedHashMap<>();
        if (rabbitTemplate == null) {
            status.put("status", "DISABLED");
            status.put("detail", "RabbitMQ not configured in this environment");
            status.put("responseTimeMs", 0);
            return status;
        }
        try {
            rabbitTemplate.execute(channel -> {
                channel.queueDeclarePassive("health.check");
                return true;
            });
            status.put("status", "UP");
            status.put("detail", "Connected");
        } catch (Exception e) {
            try {
                rabbitTemplate.getConnectionFactory().createConnection().close();
                status.put("status", "UP");
                status.put("detail", "Connected (queue not declared)");
            } catch (Exception connEx) {
                status.put("status", "DOWN");
                status.put("detail", connEx.getMessage());
                log.warn("RabbitMQ health check failed: {}", connEx.getMessage());
            }
        }
        status.put("responseTimeMs", Duration.between(start, Instant.now()).toMillis());
        return status;
    }

    public Map<String, Object> probeRedis() {
        Instant start = Instant.now();
        Map<String, Object> status = new LinkedHashMap<>();
        try {
            String pong = redisTemplate.getConnectionFactory()
                    .getConnection()
                    .ping();
            if ("PONG".equalsIgnoreCase(pong)) {
                status.put("status", "UP");
                status.put("detail", "PONG");
            } else {
                status.put("status", "DOWN");
                status.put("detail", "Unexpected response: " + pong);
            }
        } catch (Exception e) {
            status.put("status", "DOWN");
            status.put("detail", e.getMessage());
            log.warn("Redis health check failed: {}", e.getMessage());
        }
        status.put("responseTimeMs", Duration.between(start, Instant.now()).toMillis());
        return status;
    }

    public Map<String, Object> probeService(String baseUrl, String serviceName) {
        Instant start = Instant.now();
        Map<String, Object> status = new LinkedHashMap<>();
        try {
            String response = webClientBuilder.build()
                    .get()
                    .uri(baseUrl + "/actuator/health")
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(Duration.ofSeconds(3))
                    .block();
            boolean up = response != null && response.contains("UP");
            status.put("status", up ? "UP" : "DOWN");
            status.put("detail", response != null ? response : "Empty response");
        } catch (Exception e) {
            status.put("status", "DOWN");
            status.put("detail", e.getMessage());
            log.warn("{} health check failed: {}", serviceName, e.getMessage());
        }
        status.put("responseTimeMs", Duration.between(start, Instant.now()).toMillis());
        return status;
    }

    private record ServiceEndpoint(String name, String url) {}
}
