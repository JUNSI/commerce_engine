package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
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

    public Mono<List<Map<String, Object>>> listDefinitions() {
        return getClient().get()
                .uri("/api/v1/sagas/definitions")
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<List<Map<String, Object>>>unwrapData)
                .map(list -> list != null ? list : Collections.<Map<String, Object>>emptyList());
    }

    public Mono<Map<String, Object>> getDefinition(String type) {
        return getClient().get()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> saveDefinition(String type, String yaml) {
        return getClient().post()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("yaml", yaml, "user", "admin"))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
    }

    public Mono<Map<String, Object>> deleteDefinition(String type) {
        return getClient().delete()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .map(this::<Map<String, Object>>unwrapData)
                .map(map -> map != null ? map : Collections.emptyMap());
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
