package com.deepcommerce.common.web.client;

import com.deepcommerce.platform.trace.TraceContext;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared synchronous HTTP client for internal runtime-to-runtime calls.
 *
 * <p>Provides connection/request timeouts, bounded retry for idempotent GET reads,
 * automatic trace propagation and a lightweight per-origin circuit breaker. All
 * remote calls should use this client instead of ad-hoc HttpClients so timeout,
 * retry and failure behavior stay consistent.</p>
 */
public final class InternalHttpClient {

    private static final int FAILURE_THRESHOLD = 5;
    private static final Duration CIRCUIT_OPEN_DURATION = Duration.ofSeconds(30);
    private static final int GET_ATTEMPTS = 2;

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private static final ConcurrentHashMap<String, CircuitState> CIRCUITS = new ConcurrentHashMap<>();

    private InternalHttpClient() {
    }

    public record Response(int status, String body) {
    }

    public static final class InternalHttpException extends RuntimeException {
        private final boolean timeout;

        public InternalHttpException(String message, boolean timeout, Throwable cause) {
            super(message, cause);
            this.timeout = timeout;
        }

        public boolean isTimeout() {
            return timeout;
        }
    }

    private static final class CircuitState {
        private final AtomicInteger failures = new AtomicInteger();
        private volatile long openUntilMillis;

        boolean isOpen() {
            long until = openUntilMillis;
            return until > System.currentTimeMillis();
        }

        void recordSuccess() {
            failures.set(0);
            openUntilMillis = 0L;
        }

        void recordFailure() {
            int count = failures.incrementAndGet();
            if (count >= FAILURE_THRESHOLD) {
                openUntilMillis = System.currentTimeMillis() + CIRCUIT_OPEN_DURATION.toMillis();
                failures.set(0);
            }
        }
    }

    public static Response get(String url, Map<String, String> headers, Duration timeout) {
        return send("GET", url, null, headers, timeout, true);
    }

    public static Response postJson(String url, String jsonBody, Map<String, String> headers, Duration timeout) {
        return send("POST", url, jsonBody == null ? "" : jsonBody, headers, timeout, false);
    }

    private static Response send(String method, String url, String body,
                                 Map<String, String> headers, Duration timeout, boolean retryable) {
        URI uri;
        String origin;
        try {
            uri = URI.create(url);
            origin = uri.getScheme() + "://" + uri.getAuthority();
        } catch (RuntimeException e) {
            throw new InternalHttpException("Invalid internal service URL", false, e);
        }
        CircuitState circuit = CIRCUITS.computeIfAbsent(origin, key -> new CircuitState());
        if (circuit.isOpen()) {
            throw new InternalHttpException("Circuit open for " + origin, false, null);
        }
        Map<String, String> effectiveHeaders = new LinkedHashMap<>();
        if (headers != null) {
            effectiveHeaders.putAll(headers);
        }
        putIfAbsentCaseInsensitive(effectiveHeaders, TraceContext.TRACEPARENT_HEADER, TraceContext.traceparent());
        putIfAbsentCaseInsensitive(effectiveHeaders, TraceContext.TRACE_ID_HEADER, TraceContext.traceIdHeader());

        int attempts = retryable ? GET_ATTEMPTS : 1;
        HttpTimeoutException lastTimeout = null;
        IOException lastIo = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(timeout == null ? Duration.ofSeconds(3) : timeout);
                effectiveHeaders.forEach(builder::header);
                if ("POST".equals(method)) {
                    builder.header("Content-Type", "application/json");
                    builder.POST(HttpRequest.BodyPublishers.ofString(body));
                } else {
                    builder.GET();
                }
                HttpResponse<String> response = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 500) {
                    circuit.recordFailure();
                    if (attempt < attempts) {
                        continue;
                    }
                } else {
                    circuit.recordSuccess();
                }
                return new Response(response.statusCode(), response.body());
            } catch (HttpTimeoutException e) {
                lastTimeout = e;
                circuit.recordFailure();
            } catch (IOException e) {
                lastIo = e;
                circuit.recordFailure();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InternalHttpException("Internal service call interrupted", false, e);
            }
        }
        if (lastTimeout != null) {
            throw new InternalHttpException("Internal service call timed out: " + origin, true, lastTimeout);
        }
        throw new InternalHttpException("Internal service call failed: "
                + (lastIo == null ? origin : lastIo.getClass().getSimpleName()), false, lastIo);
    }

    private static void putIfAbsentCaseInsensitive(Map<String, String> headers, String name, String value) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return;
            }
        }
        headers.put(name, value);
    }
}
