package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API Discovery Controller — 聚合各下游服务的 OpenAPI (springdoc) 定义，
 * 为 Developer Portal 提供统一、动态的 API 文档来源。
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/discovery")
@RequiredArgsConstructor
@RequirePermission("dp:api:view")
public class ApiDiscoveryController {

    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://order-service:8081}")
    private String orderServiceUrl;

    @Value("${service.payment.url:http://payment-service:8082}")
    private String paymentServiceUrl;

    @Value("${service.inventory.url:http://inventory-service:8083}")
    private String inventoryServiceUrl;

    @Value("${service.cart.url:http://cart-service:8084}")
    private String cartServiceUrl;

    @Value("${service.catalog.url:http://catalog-service:8085}")
    private String catalogServiceUrl;

    @Value("${service.customer.url:http://customer-service:8086}")
    private String customerServiceUrl;

    @Value("${service.saga-orchestrator.url:http://saga-orchestrator-service:8102}")
    private String sagaOrchestratorUrl;

    private final List<ServiceEntry> services = List.of(
            new ServiceEntry("order", "Order Service", "v1", "订单域服务（创建、确认、风控、退货、补发）"),
            new ServiceEntry("payment", "Payment Service", "v1", "支付域服务（创建、调起、回调、退款、分期）"),
            new ServiceEntry("inventory", "Inventory Service", "v1", "库存域服务（预占、释放、转换、补货登记）"),
            new ServiceEntry("cart", "Cart Service", "v1", "购物车域服务（创建、更新、分拆结账、促销）"),
            new ServiceEntry("catalog", "Catalog Service", "v1", "商品目录域服务（查询、搜索、ES 索引）"),
            new ServiceEntry("customer", "Customer Service", "v1", "客户域服务（创建、更新、档案、绑定）"),
            new ServiceEntry("saga-orchestrator", "Saga Orchestrator", "v1", "Saga 编排引擎（定义管理、执行、时间线）")
    );

    @GetMapping("/services")
    public Result<List<Map<String, Object>>> listServices() {
        List<Map<String, Object>> result = services.stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id());
            m.put("name", s.name());
            m.put("version", s.version());
            m.put("description", s.description());
            m.put("openapiUrl", resolveBaseUrl(s.id()) + "/v3/api-docs");
            m.put("swaggerUiUrl", resolveBaseUrl(s.id()) + "/swagger-ui.html");
            // Probe availability
            boolean available = probeOpenApi(s.id());
            m.put("available", available);
            return m;
        }).toList();
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @GetMapping("/openapi/{serviceId}")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> getOpenApi(@PathVariable String serviceId) {
        String url = resolveBaseUrl(serviceId) + "/v3/api-docs";
        try {
            Map<String, Object> openApi = webClientBuilder.build()
                    .get()
                    .uri(url)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
            return Result.ok(openApi != null ? openApi : Map.of(), TraceContext.getOrCreate());
        } catch (Exception e) {
            log.warn("Failed to fetch OpenAPI from {}: {}", url, e.getMessage());
            return Result.ok(Map.of("error", "Service unavailable", "detail", e.getMessage()), TraceContext.getOrCreate());
        }
    }

    private String resolveBaseUrl(String serviceId) {
        return switch (serviceId) {
            case "order" -> orderServiceUrl;
            case "payment" -> paymentServiceUrl;
            case "inventory" -> inventoryServiceUrl;
            case "cart" -> cartServiceUrl;
            case "catalog" -> catalogServiceUrl;
            case "customer" -> customerServiceUrl;
            case "saga-orchestrator" -> sagaOrchestratorUrl;
            default -> "";
        };
    }

    private boolean probeOpenApi(String serviceId) {
        String url = resolveBaseUrl(serviceId) + "/v3/api-docs";
        try {
            webClientBuilder.build()
                    .get()
                    .uri(url)
                    .retrieve()
                    .toBodilessEntity()
                    .block();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public record ServiceEntry(String id, String name, String version, String description) {}
}
