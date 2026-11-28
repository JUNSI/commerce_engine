package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class SagaOrchestratorClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.saga-orchestrator.url:http://saga-orchestrator-service:8102}")
    private String sagaOrchestratorUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(sagaOrchestratorUrl).build();
    }

    public Mono<List<Map<String, Object>>> listDefinitions() {
        return getClient().get()
                .uri("/api/v1/sagas/definitions")
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<>() {});
    }

    public Mono<Map<String, Object>> getDefinition(String type) {
        return getClient().get()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<>() {});
    }

    public Mono<Map<String, Object>> saveDefinition(String type, String yaml) {
        return getClient().post()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("yaml", yaml, "user", "admin"))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<>() {});
    }

    public Mono<Map<String, Object>> deleteDefinition(String type) {
        return getClient().delete()
                .uri("/api/v1/sagas/definitions/{type}", type)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<>() {});
    }
}
