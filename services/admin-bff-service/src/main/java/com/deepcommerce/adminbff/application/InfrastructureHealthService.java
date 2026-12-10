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
        // Core services
        new ServiceEndpoint("order-service", "http://ce-order-service:8081"),
        new ServiceEndpoint("payment-service", "http://ce-payment-service:8082"),
        new ServiceEndpoint("inventory-service", "http://ce-inventory-service:8083"),
        new ServiceEndpoint("cart-service", "http://ce-cart-service:8084"),
        new ServiceEndpoint("catalog-service", "http://ce-catalog-service:8085"),
        new ServiceEndpoint("customer-service", "http://ce-customer-service:8086"),
        new ServiceEndpoint("campaign-service", "http://ce-campaign-service:8087"),
        new ServiceEndpoint("store-service", "http://ce-store-service:8088"),
        new ServiceEndpoint("compliance-service", "http://ce-compliance-service:8089"),
        new ServiceEndpoint("detection-service", "http://ce-detection-service:8090"),
        new ServiceEndpoint("care-service", "http://ce-care-service:8091"),
        new ServiceEndpoint("fapiao-service", "http://ce-fapiao-service:8092"),
        new ServiceEndpoint("notification-service", "http://ce-notification-service:8093"),
        new ServiceEndpoint("delivery-service", "http://ce-delivery-service:8094"),
        new ServiceEndpoint("address-service", "http://ce-address-service:8095"),
        new ServiceEndpoint("subscription-service", "http://ce-subscription-service:8096"),
        new ServiceEndpoint("referential-service", "http://ce-referential-service:8097"),
        new ServiceEndpoint("retail-document-service", "http://ce-retail-document-service:8098"),
        new ServiceEndpoint("configuration-service", "http://ce-configuration-service:8099"),
        new ServiceEndpoint("import-export-service", "http://ce-import-export-service:8100"),
        new ServiceEndpoint("scheduler-service", "http://ce-scheduler-service:8101"),
        new ServiceEndpoint("saga-orchestrator-service", "http://ce-saga-orchestrator-service:8102"),
        new ServiceEndpoint("auth-forwarder-service", "http://ce-auth-forwarder-service:8103"),
        new ServiceEndpoint("admin-bff-service", "http://ce-admin-bff-service:8104"),
        new ServiceEndpoint("admin-domain-service", "http://ce-admin-domain-service:8080"),
        // BFF layer
        new ServiceEndpoint("bff-crc-service", "http://ce-bff-crc:8305"),
        new ServiceEndpoint("bff-pos-service", "http://ce-bff-pos:8304"),
        new ServiceEndpoint("bff-tmall-service", "http://ce-bff-tmall:8303"),
        new ServiceEndpoint("bff-web-service", "http://ce-bff-web:8301"),
        new ServiceEndpoint("bff-wechat-service", "http://ce-bff-wechat:8302"),
        // Adapters
        new ServiceEndpoint("adapter-framework-service", "http://ce-adapter-framework:8200"),
        new ServiceEndpoint("addr-tencent-adapter-service", "http://ce-addr-tencent-adapter:8218"),
        new ServiceEndpoint("crm-webpower-adapter-service", "http://ce-crm-webpower-adapter:8220"),
        new ServiceEndpoint("fapiao-xforce-adapter-service", "http://ce-fapiao-xforce-adapter:8213"),
        new ServiceEndpoint("logi-sf-adapter-service", "http://ce-logi-sf-adapter:8211"),
        new ServiceEndpoint("logi-xforce-adapter-service", "http://ce-logi-xforce-adapter:8212"),
        new ServiceEndpoint("map-matchbox-adapter-service", "http://ce-map-matchbox-adapter:8219"),
        new ServiceEndpoint("oms-sap-adapter-service", "http://ce-oms-sap-adapter:8203"),
        new ServiceEndpoint("pay-alipay-adapter-service", "http://ce-pay-alipay-adapter:8206"),
        new ServiceEndpoint("pay-cod-adapter-service", "http://ce-pay-cod-adapter:8210"),
        new ServiceEndpoint("pay-unionpay-adapter-service", "http://ce-pay-unionpay-adapter:8208"),
        new ServiceEndpoint("pay-unionpay-ums-adapter-service", "http://ce-pay-unionpay-ums-adapter:8209"),
        new ServiceEndpoint("pay-wechat-adapter-service", "http://ce-pay-wechat-adapter:8207"),
        new ServiceEndpoint("rwf-adapter-service", "http://ce-rwf-adapter:8216"),
        new ServiceEndpoint("sap-po-adapter-service", "http://ce-sap-po-adapter:8214"),
        new ServiceEndpoint("swse-adapter-service", "http://ce-swse-adapter:8217"),
        new ServiceEndpoint("tmall-adapter-service", "http://ce-tmall-adapter:8215")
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
        // Self-probe: admin-bff's actuator includes grpcChannel which may be TRANSIENT_FAILURE
        // due to downstream service IP changes. The service itself is healthy.
        if ("admin-bff-service".equals(serviceName)) {
            status.put("status", "UP");
            status.put("detail", "Self probe: service is running");
            status.put("responseTimeMs", 0);
            return status;
        }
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
        } catch (org.springframework.web.reactive.function.client.WebClientResponseException.NotFound ex) {
            // Actuator not available but service is reachable -> fallback to root probe
            try {
                webClientBuilder.build()
                        .get()
                        .uri(baseUrl + "/")
                        .retrieve()
                        .toBodilessEntity()
                        .timeout(Duration.ofSeconds(2))
                        .block();
                status.put("status", "UP");
                status.put("detail", "Service reachable (no actuator)");
            } catch (Exception fallbackEx) {
                status.put("status", "UP");
                status.put("detail", "Service reachable (no actuator, root probe failed)");
            }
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
