package com.deepcommerce.adapterframework.http;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.adapterframework.operation.*;
import jakarta.annotation.PreDestroy;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.function.Function;
import org.springframework.web.reactive.function.client.WebClientRequestException;

/**
 * Abstract HTTP adapter base class providing Resilience4j protection,
 * traceparent propagation, budget tracking, and message audit hooks.
 */
@Slf4j
public abstract class BaseHttpAdapter {

    private final WebClient webClient;
    private final CircuitBreakerRegistry cbRegistry;
    private final RetryRegistry retryRegistry;
    private final TimeLimiterRegistry tlRegistry;
    private final ScopedOperationExecutor operationExecutor;

    protected BaseHttpAdapter(WebClient webClient, CircuitBreakerRegistry cbRegistry,
                              RetryRegistry retryRegistry, TimeLimiterRegistry tlRegistry) {
        this(webClient, cbRegistry, retryRegistry, tlRegistry, new ScopedOperationExecutor());
    }

    protected BaseHttpAdapter(WebClient webClient, CircuitBreakerRegistry cbRegistry,
                              RetryRegistry retryRegistry, TimeLimiterRegistry tlRegistry,
                              ScopedOperationExecutor operationExecutor) {
        this.webClient = webClient;
        this.cbRegistry = cbRegistry;
        this.retryRegistry = retryRegistry;
        this.tlRegistry = tlRegistry;
        this.operationExecutor = operationExecutor;
    }

    protected abstract String adapterName();

    /** New typed operations use scoped workers; legacy String operations are not business evidence. */
    protected ExternalOperationResult executeOperation(OmsOperationRequest request, OperationSource source,
                                                         Callable<ExternalObservation> operation) {
        if (!adapterName().equals(request.scope().connectorId())) {
            return new ExternalOperationResult(request, OperationStatus.MISCONFIGURED, null,
                    java.time.Instant.now(), source, "CONNECTOR_SCOPE_MISMATCH");
        }
        return operationExecutor.execute(request, source, operation);
    }

    protected ExternalOperationResult postOperation(OmsOperationRequest request, String uri, Object body,
                                                     Function<String, ExternalObservation> decode) {
        return postOperation(request, OperationSource.REAL, uri, body, decode);
    }

    protected ExternalOperationResult postOperation(OmsOperationRequest request, OperationSource source, String uri, Object body,
                                                     Function<String, ExternalObservation> decode) {
        if (request.query()) throw new IllegalArgumentException("A query cannot use mutation transport");
        return executeOperation(request, source, () -> postObservation(request, uri, body, decode));
    }

    protected ExternalOperationResult queryOperation(OmsOperationRequest request, String uri,
                                                      Function<String, ExternalObservation> decode) {
        return queryOperation(request, OperationSource.REAL, uri, decode);
    }

    protected ExternalOperationResult queryOperation(OmsOperationRequest request, OperationSource source, String uri,
                                                      Function<String, ExternalObservation> decode) {
        if (!request.query()) throw new IllegalArgumentException("Original-result query command required");
        return executeOperation(request, source, () -> queryObservation(request, uri, decode));
    }

    /** Single transport attempts for providers registered with the runtime executor. */
    protected ExternalObservation postObservation(OmsOperationRequest request, String uri, Object body,
            Function<String, ExternalObservation> decode) {
        if (request.query()) throw new IllegalArgumentException("A query cannot use mutation transport");
        return typedResponse(webClient.post().uri(uri)
                .headers(headers -> operationHeaders(headers, request)).bodyValue(body)
                .exchangeToMono(response -> decodeResponse(response, decode)), false);
    }

    protected ExternalObservation queryObservation(OmsOperationRequest request, String uri,
            Function<String, ExternalObservation> decode) {
        if (!request.query()) throw new IllegalArgumentException("Original-result query command required");
        return typedResponse(webClient.get().uri(uri)
                .headers(headers -> operationHeaders(headers, request))
                .exchangeToMono(response -> decodeResponse(response, decode)), true);
    }

    private void operationHeaders(HttpHeaders headers, OmsOperationRequest request) {
        headers.addAll(defaultHeaders());
        headers.set("X-Tenant-Id", request.scope().tenantId());
        headers.set("X-Request-Id", request.requestReference());
    }

    private ExternalObservation typedResponse(Mono<ExternalObservation> response, boolean query) {
        try {
            return response.switchIfEmpty(Mono.error(new ConnectorFault(ConnectorFault.Kind.UNCERTAIN))).block();
        } catch (WebClientRequestException failure) {
            throw new ConnectorFault(query ? ConnectorFault.Kind.UNAVAILABLE : ConnectorFault.Kind.UNCERTAIN);
        }
    }

    private Mono<ExternalObservation> decodeResponse(ClientResponse response, Function<String, ExternalObservation> decode) {
        int status = response.statusCode().value();
        if (status >= 200 && status < 300) return response.bodyToMono(String.class).map(decode);
        ConnectorFault.Kind kind;
        if (status == 401 || status == 403) {
            kind = ConnectorFault.Kind.MISCONFIGURED;
        } else if (status >= 500 && status < 600) {
            kind = ConnectorFault.Kind.UNAVAILABLE;
        } else {
            // A conflict, rate limit or other unmapped response cannot settle the original operation.
            kind = ConnectorFault.Kind.UNCERTAIN;
        }
        return response.releaseBody().then(Mono.error(new ConnectorFault(kind)));
    }

    @PreDestroy
    public void closeOperationExecutor() { operationExecutor.close(); }

    protected String traceparent() {
        String traceId = TraceContext.getOrCreate();
        String spanId = traceId.substring(0, 16);
        return String.format("00-%s-%s-01", traceId, spanId);
    }

    protected HttpHeaders defaultHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("traceparent", traceparent());
        headers.set("X-Budget-Remaining", String.valueOf(ResilienceBudget.getRemaining()));
        return headers;
    }

    protected <T> T execute(String operation, Supplier<T> supplier) {
        String name = adapterName() + "_" + operation;
        CircuitBreaker cb = cbRegistry.circuitBreaker(name);
        Retry retry = retryRegistry.retry(name);
        TimeLimiter tl = tlRegistry.timeLimiter(name);

        Supplier<T> decorated = CircuitBreaker.decorateSupplier(cb, supplier);
        Supplier<T> withRetry = Retry.decorateSupplier(retry, decorated);
        Callable<T> withTimeLimit = TimeLimiter.decorateFutureSupplier(tl,
                () -> CompletableFuture.supplyAsync(withRetry));

        try {
            return withTimeLimit.call();
        } catch (Exception e) {
            log.error("Adapter {} operation {} failed", adapterName(), operation, e);
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                    "Adapter " + adapterName() + " " + operation + " failed: " + e.getMessage());
        }
    }

    protected Mono<String> postJson(String uri, Object body) {
        return webClient.post()
                .uri(uri)
                .headers(h -> h.addAll(defaultHeaders()))
                .bodyValue(body)
                .exchangeToMono(resp -> handleResponse(resp, uri));
    }

    protected Mono<String> getJson(String uri, Map<String, String> params) {
        return webClient.get()
                .uri(uri, b -> {
                    params.forEach(b::queryParam);
                    return b.build();
                })
                .headers(h -> h.addAll(defaultHeaders()))
                .exchangeToMono(resp -> handleResponse(resp, uri));
    }

    protected Mono<String> deleteJson(String uri) {
        return webClient.delete()
                .uri(uri)
                .headers(h -> h.addAll(defaultHeaders()))
                .exchangeToMono(resp -> handleResponse(resp, uri));
    }

    /**
     * Lightweight HTTP connectivity probe. Accepts any HTTP status as long as the server responds.
     */
    protected String probeHttp(String uri) {
        try {
            Integer status = webClient.get()
                    .uri(uri)
                    .headers(h -> h.addAll(defaultHeaders()))
                    .exchangeToMono(resp -> Mono.just(resp.statusCode().value()))
                    .timeout(Duration.ofSeconds(5))
                    .block();
            log.debug("Adapter {} probe {} -> HTTP {}", adapterName(), uri, status);
            return "UP";
        } catch (Exception e) {
            log.warn("Adapter {} probe {} failed: {}", adapterName(), uri, e.getMessage());
            return "DOWN (" + e.getMessage() + ")";
        }
    }

    private Mono<String> handleResponse(ClientResponse resp, String uri) {
        if (resp.statusCode().is2xxSuccessful()) {
            return resp.bodyToMono(String.class);
        }
        return resp.bodyToMono(String.class)
                .defaultIfEmpty("empty body")
                .flatMap(body -> {
                    log.error("Adapter {} HTTP error {} on {}: {}", adapterName(), resp.statusCode(), uri, body);
                    return Mono.error(new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                            "HTTP " + resp.statusCode() + " from " + uri));
                });
    }
}
