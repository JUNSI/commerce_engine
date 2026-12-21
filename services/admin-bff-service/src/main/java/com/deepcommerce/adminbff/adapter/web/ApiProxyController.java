package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.Map;
import java.util.Set;

/**
 * Read-only API Playground proxy. Mutating requests are rejected so a single permission
 * can never bypass downstream domain authorization or write governance. Downstream error
 * status codes are propagated instead of being wrapped as HTTP 200.
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/proxy")
@RequirePermission("dp:api:playground")
@RequiredArgsConstructor
public class ApiProxyController {

    private final WebClient.Builder webClientBuilder;
    private final AuditService auditService;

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

    private static final Set<String> ALLOWED_METHODS = Set.of("GET");
    private static final Set<String> BLOCKED_PATH_SEGMENTS = Set.of(
            "actuator", "env", "beans", "metrics", "loggers", "heapdump", "threaddump");

    public record ProxyResponse(int status, String body) {}

    @RequirePermission("dp:api:playground")
    @PostMapping
    public ResponseEntity<Result<ProxyResponse>> proxy(@RequestBody ProxyRequest request) {
        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "Proxy request body is required", TraceContext.getOrCreate()));
        }
        String method = request.method() != null ? request.method().toUpperCase() : "GET";
        if (!ALLOWED_METHODS.contains(method)) {
            auditProxyWrite(method, request, 405);
            return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(Result.error(
                    "METHOD_NOT_ALLOWED", "API proxy is read-only; only GET is allowed", TraceContext.getOrCreate()));
        }
        String baseUrl = resolveBaseUrl(request.service());
        if (baseUrl.isEmpty()) {
            auditProxyWrite(method, request, 400);
            return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "Unknown service: " + request.service(), TraceContext.getOrCreate()));
        }
        String path = request.path() != null ? request.path().trim() : "/";
        if (path.isEmpty()) {
            path = "/";
        }
        String lowerPath = path.toLowerCase();
        if (!path.startsWith("/") || path.contains("..") || lowerPath.contains("%2e%2e")
                || lowerPath.contains("://") || lowerPath.contains("%3a%2f")) {
            auditProxyWrite(method, request, 400);
            return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "Invalid proxy path", TraceContext.getOrCreate()));
        }
        for (String blocked : BLOCKED_PATH_SEGMENTS) {
            if (lowerPath.contains("/" + blocked + "/") || lowerPath.endsWith("/" + blocked)) {
                auditProxyWrite(method, request, 403);
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Result.error("FORBIDDEN", "Access to internal endpoints is forbidden", TraceContext.getOrCreate()));
            }
        }

        String fullUrl = baseUrl.replaceAll("/+$", "") + path;
        WebClient.RequestHeadersSpec<?> spec = webClientBuilder.build().get().uri(fullUrl);
        if (request.headers() != null) {
            Set<String> safeHeaders = Set.of("content-type", "accept", "x-channel", "idempotency-key", "x-request-id");
            for (Map.Entry<String, Object> entry : request.headers().entrySet()) {
                if (safeHeaders.contains(entry.getKey().toLowerCase())) {
                    spec = spec.header(entry.getKey(), entry.getValue().toString());
                }
            }
        }

        try {
            String responseBody = spec.retrieve()
                    .onStatus(HttpStatusCode::isError, clientResponse ->
                            clientResponse.bodyToMono(String.class)
                                    .map(body -> new ProxyException(clientResponse.statusCode().value(), body)))
                    .bodyToMono(String.class)
                    .block();
            auditProxyWrite(method, request, 200);
            return ResponseEntity.ok(Result.ok(new ProxyResponse(200, responseBody), TraceContext.getOrCreate()));
        } catch (ProxyException e) {
            auditProxyWrite(method, request, e.status);
            return ResponseEntity.status(resolveStatus(e.status))
                    .body(Result.error(String.valueOf(e.status), e.body, TraceContext.getOrCreate()));
        } catch (WebClientResponseException e) {
            int status = e.getStatusCode().value();
            auditProxyWrite(method, request, status);
            return ResponseEntity.status(resolveStatus(status))
                    .body(Result.error(String.valueOf(status), e.getResponseBodyAsString(), TraceContext.getOrCreate()));
        } catch (Exception e) {
            log.warn("Proxy unexpected error {} -> {} {}: {}", request.service(), method, path, e.getMessage());
            auditProxyWrite(method, request, 502);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Result.error("502", "Proxy failed: " + e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private static HttpStatus resolveStatus(int status) {
        HttpStatus resolved = HttpStatus.resolve(status);
        return resolved != null ? resolved : HttpStatus.BAD_GATEWAY;
    }

    private void auditProxyWrite(String method, ProxyRequest request, int status) {
        try {
            UserContext ctx = UserContext.get();
            String operator = ctx != null && ctx.getUsername() != null ? ctx.getUsername()
                    : ctx != null ? ctx.getUserId() : "anonymous";
            String result = status >= 200 && status < 300 ? "SUCCESS" : "HTTP_" + status;
            String path = request.path() != null && !request.path().isBlank() ? request.path() : "/";
            auditService.recordAction("API_PROXY", request.service() + " " + path, "PROXY_" + method,
                    operator, result, null, null);
        } catch (Exception e) {
            log.warn("Failed to audit API proxy request: {}", e.getMessage());
        }
    }

    private String resolveBaseUrl(String serviceId) {
        if (serviceId == null) {
            return "";
        }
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
