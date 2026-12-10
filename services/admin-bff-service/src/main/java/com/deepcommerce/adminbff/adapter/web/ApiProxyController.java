package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.Map;
import java.util.Set;

/**
 * API Proxy Controller — 为 Developer Portal Playground 提供统一代理入口。
 * 前端通过 BFF 间接调用下游服务，解决 CORS 和认证头注入问题。
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/proxy")
@RequiredArgsConstructor
public class ApiProxyController {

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

    private static final Set<String> ALLOWED_METHODS = Set.of("GET", "POST", "PUT", "DELETE", "PATCH");
    private static final Set<String> BLOCKED_PATH_SEGMENTS = Set.of("actuator", "env", "beans", "metrics", "loggers", "heapdump", "threaddump");

    public record ProxyResponse(int status, String body) {}

    @PostMapping
    @SuppressWarnings("unchecked")
    public Result<ProxyResponse> proxy(@RequestBody ProxyRequest request) {
        // Validate method
        String method = request.method() != null ? request.method().toUpperCase() : "GET";
        if (!ALLOWED_METHODS.contains(method)) {
            return Result.ok(new ProxyResponse(400, "{\"error\":\"Method not allowed: " + method + "\"}"), TraceContext.getOrCreate());
        }

        // Validate service
        String baseUrl = resolveBaseUrl(request.service());
        if (baseUrl.isEmpty()) {
            return Result.ok(new ProxyResponse(400, "{\"error\":\"Unknown service: " + request.service() + "\"}"), TraceContext.getOrCreate());
        }

        // Validate path (block internal actuator endpoints)
        String path = request.path() != null ? request.path() : "/";
        if (path.isEmpty()) path = "/";
        for (String blocked : BLOCKED_PATH_SEGMENTS) {
            if (path.toLowerCase().contains("/" + blocked + "/") || path.toLowerCase().endsWith("/" + blocked)) {
                return Result.ok(new ProxyResponse(403, "{\"error\":\"Access to internal endpoints is forbidden\"}"), TraceContext.getOrCreate());
            }
        }

        // Build full URL
        String fullUrl = baseUrl + (path.startsWith("/") ? path : "/" + path);

        // Build WebClient request
        WebClient.RequestHeadersSpec<?> spec = switch (method) {
            case "GET" -> webClientBuilder.build().get().uri(fullUrl);
            case "DELETE" -> webClientBuilder.build().delete().uri(fullUrl);
            case "POST" -> webClientBuilder.build().post().uri(fullUrl);
            case "PUT" -> webClientBuilder.build().put().uri(fullUrl);
            case "PATCH" -> webClientBuilder.build().patch().uri(fullUrl);
            default -> webClientBuilder.build().get().uri(fullUrl);
        };

        // Forward safe headers
        if (request.headers() != null) {
            Set<String> safeHeaders = Set.of("content-type", "accept", "x-channel", "idempotency-key", "x-request-id");
            WebClient.RequestHeadersSpec<?> mutableSpec = spec;
            for (Map.Entry<String, Object> entry : request.headers().entrySet()) {
                if (safeHeaders.contains(entry.getKey().toLowerCase())) {
                    mutableSpec = mutableSpec.header(entry.getKey(), entry.getValue().toString());
                }
            }
            spec = mutableSpec;
        }

        // Add body for mutating methods
        if ((method.equals("POST") || method.equals("PUT") || method.equals("PATCH")) && request.body() != null && spec instanceof WebClient.RequestBodySpec bodySpec) {
            bodySpec.bodyValue(request.body());
        }

        try {
            String responseBody = spec.retrieve()
                    .onStatus(HttpStatusCode::isError, clientResponse ->
                            clientResponse.bodyToMono(String.class)
                                    .map(body -> new ProxyException(clientResponse.statusCode().value(), body)))
                    .bodyToMono(String.class)
                    .block();

            return Result.ok(new ProxyResponse(200, responseBody), TraceContext.getOrCreate());
        } catch (ProxyException e) {
            log.warn("Proxy error {} -> {} {}: status={}", request.service(), method, path, e.status);
            return Result.ok(new ProxyResponse(e.status, e.body), TraceContext.getOrCreate());
        } catch (WebClientResponseException e) {
            log.warn("Proxy WebClient error {} -> {} {}: status={}", request.service(), method, path, e.getStatusCode());
            return Result.ok(new ProxyResponse(e.getStatusCode().value(), e.getResponseBodyAsString()), TraceContext.getOrCreate());
        } catch (Exception e) {
            log.warn("Proxy unexpected error {} -> {} {}: {}", request.service(), method, path, e.getMessage());
            return Result.ok(new ProxyResponse(502, "{\"error\":\"Proxy failed\",\"detail\":\"" + e.getMessage().replace("\"", "\\\"") + "\"}"), TraceContext.getOrCreate());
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

    public record ProxyRequest(String service, String method, String path,
                                Map<String, Object> headers, Object body) {}

    private static class ProxyException extends RuntimeException {
        final int status;
        final String body;
        ProxyException(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
