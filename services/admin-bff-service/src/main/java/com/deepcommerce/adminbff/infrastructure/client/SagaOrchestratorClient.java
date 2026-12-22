package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class SagaOrchestratorClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.saga-orchestrator.url:http://saga-orchestrator-service:8102}")
    private String sagaOrchestratorUrl;

    @Value("${ce.admin.internal-service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(sagaOrchestratorUrl).build();
    }

    /** Orchestrator returns Result{data, code, traceId}; unwrap the data field. */
    @SuppressWarnings("unchecked")
    private <T> T unwrapData(Map<String, Object> result) {
        if (result == null) return null;
        Object data = result.get("data");
        if (data == null) {
            log.warn("Orchestrator response missing 'data' field: {}", result);
            return null;
        }
        return (T) data;
    }

    private WebClient.RequestHeadersSpec<?> withActor(WebClient.RequestHeadersSpec<?> spec) {
        WebClient.RequestHeadersSpec<?> current = spec;
        if (internalServiceToken != null && !internalServiceToken.isBlank()) {
            current = current.header("X-Internal-Service-Token", internalServiceToken);
        }
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            String authorization = servletAttrs.getRequest().getHeader("Authorization");
            if (authorization != null && !authorization.isBlank()) {
                current = current.header("Authorization", authorization);
            }
        }
        UserContext ctx = UserContext.get();
        if (ctx != null) {
            if (ctx.getUserId() != null && !ctx.getUserId().isBlank()) {
                current = current.header("X-User-Id", ctx.getUserId());
            }
            String username = ctx.getUsername() != null && !ctx.getUsername().isBlank()
                ? ctx.getUsername() : ctx.getUserId();
            if (username != null && !username.isBlank()) {
                current = current.header("X-Username", username);
                current = current.header("X-Operator", username);
            }
            if (ctx.getRoles() != null && !ctx.getRoles().isEmpty()) {
                current = current.header("X-User-Roles", String.join(",", ctx.getRoles()));
            }
        }
        return current;
    }

    public Mono<List<Map<String, Object>>> listDefinitions() {
        return withActor(getClient().get()
                .uri("/api/v1/sagas/definitions"))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<List<Map<String, Object>>>unwrapData)
                .map(list -> list != null ? list : Collections.<Map<String, Object>>emptyList());
    }

    public Mono<Map<String, Object>> getDefinition(String type) {
        return withActor(getClient().get()
                .uri("/api/v1/sagas/definitions/{type}", type))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) {
                        throw new IllegalStateException("Saga orchestrator returned no definition data");
                    }
                    return data;
                });
    }

    public Mono<List<Map<String, Object>>> listDefinitionVersions(String type) {
        return withActor(getClient().get()
                .uri("/api/v1/sagas/definitions/{type}/versions", type))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<List<Map<String, Object>>>unwrapData)
                .map(list -> list != null ? list : List.of());
    }

    public Mono<Map<String, Object>> getDefinitionImpact(String type) {
        return withActor(getClient().get()
                .uri("/api/v1/sagas/definitions/{type}/impact", type))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) throw new IllegalStateException("Saga orchestrator returned no impact data");
                    return data;
                });
    }

    public Mono<Map<String, Object>> saveDefinition(String type, Map<String, Object> payload) {
        return withActor(getClient().post()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) throw new IllegalStateException("Saga orchestrator returned no save result");
                    return data;
                });
    }

    public Mono<Map<String, Object>> discardDefinition(String type, Map<String, Object> payload) {
        return withActor(getClient().post()
                .uri("/api/v1/sagas/definitions/{type}/discard", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload == null ? Map.of() : payload))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) throw new IllegalStateException("Saga orchestrator returned no discard result");
                    return data;
                });
    }

    public Mono<Map<String, Object>> deleteDefinition(String type) {
        return withActor(getClient().delete()
                .uri("/api/v1/sagas/definitions/{type}", type))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) throw new IllegalStateException("Saga orchestrator returned no delete result");
                    return data;
                });
    }

    public Mono<Map<String, Object>> validateDefinition(String type, Map<String, Object> payload) {
        return withActor(getClient().post()
                .uri("/api/v1/sagas/definitions/{type}/validate", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload == null ? Map.of() : payload))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    return data != null ? data : Map.of();
                });
    }

    public Mono<Map<String, Object>> dryRunDefinition(String type, Map<String, Object> payload) {
        return withActor(getClient().post()
                .uri("/api/v1/sagas/definitions/{type}/dry-run", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload == null ? Map.of() : payload))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    return data != null ? data : Map.of();
                });
    }

    public Mono<Map<String, Object>> approveDefinition(String type, Map<String, Object> payload) {
        return lifecycleAction(type, "approve", payload);
    }

    public Mono<Map<String, Object>> prepareDefinition(String type, Map<String, Object> payload) {
        return lifecycleAction(type, "prepare", payload);
    }

    public Mono<Map<String, Object>> activateDefinition(String type, Map<String, Object> payload) {
        return lifecycleAction(type, "activate", payload);
    }

    public Mono<Map<String, Object>> rollbackDefinition(String type, Map<String, Object> payload) {
        return lifecycleAction(type, "rollback", payload);
    }

    private Mono<Map<String, Object>> lifecycleAction(String type, String action, Map<String, Object> payload) {
        return withActor(getClient().post()
                .uri("/api/v1/sagas/definitions/{type}/{action}", type, action)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload == null ? Map.of() : payload))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(result -> {
                    Map<String, Object> data = unwrapData(result);
                    if (data == null) throw new IllegalStateException("Saga orchestrator returned no result for " + action);
                    return data;
                });
    }

    public Mono<Map<String, Object>> startSaga(String type, Map<String, Object> payload) {
        return getClient().post()
                .uri("/api/v1/sagas")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("type", type, "payload", payload != null ? payload : Map.of()))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> getSaga(Long id) {
        return getClient().get()
                .uri("/api/v1/sagas/{id}", id)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> compensateSaga(Long id, String reason) {
        return getClient().post()
                .uri("/api/v1/sagas/{id}/compensate", id)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reason", reason != null ? reason : "manual"))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> resumeSaga(Long id) {
        return getClient().post()
                .uri("/api/v1/sagas/{id}/resume", id)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> getSagaTimeline(Long id) {
        return getClient().get()
                .uri("/api/v1/sagas/{id}/timeline", id)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }
}
