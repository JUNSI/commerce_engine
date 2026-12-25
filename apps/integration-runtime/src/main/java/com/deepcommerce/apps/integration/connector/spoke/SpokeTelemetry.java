package com.deepcommerce.apps.integration.connector.spoke;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory real telemetry for external spoke transports (success/failure/retry/latency/
 * circuit state). Values are derived only from actual calls; no synthetic baseline is
 * pre-populated. Also publishes Micrometer counters for Prometheus scraping.
 */
@Slf4j
@Component
public class SpokeTelemetry {

    private final Map<String, CounterState> states = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    private static final class CounterState {
        long total;
        long success;
        long failure;
        long retries;
        long circuitOpenCount;
        Integer lastStatus;
        long lastLatencyMs;
        long maxLatencyMs;
        String lastError;
        String lastCalledAt;
        boolean circuitOpen;
    }

    public void record(String key, String method, String path, Integer status, long latencyMs,
                       boolean success, long retries, boolean circuitOpen, String error) {
        CounterState state = states.computeIfAbsent(key, k -> new CounterState());
        synchronized (state) {
            state.total++;
            if (success) state.success++; else state.failure++;
            state.retries += Math.max(retries, 0);
            if (circuitOpen) {
                state.circuitOpenCount++;
                state.circuitOpen = true;
            } else if (success) {
                state.circuitOpen = false;
            }
            state.lastStatus = status;
            state.lastLatencyMs = latencyMs;
            state.maxLatencyMs = Math.max(state.maxLatencyMs, latencyMs);
            state.lastError = error;
            state.lastCalledAt = Instant.now().toString();
        }
        if (meterRegistry != null) {
            try {
                meterRegistry.counter("ce_spoke_requests_total", "spoke", key,
                    "outcome", success ? "success" : "failure").increment();
                if (retries > 0) {
                    meterRegistry.counter("ce_spoke_retries_total", "spoke", key).increment(retries);
                }
                if (circuitOpen) {
                    meterRegistry.counter("ce_spoke_circuit_open_total", "spoke", key).increment();
                }
                meterRegistry.summary("ce_spoke_latency_ms", "spoke", key).record(latencyMs);
            } catch (Exception e) {
                log.debug("Spoke telemetry metric record failed: {}", e.getMessage());
            }
        }
    }

    public void markCircuitOpen(String key, boolean open) {
        CounterState state = states.computeIfAbsent(key, k -> new CounterState());
        synchronized (state) {
            state.circuitOpen = open;
        }
    }

    public List<Map<String, Object>> snapshot() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String key : SpokeReadinessService.SPOKE_KEYS) {
            CounterState state = states.get(key);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            if (state == null) {
                row.put("totalRequests", 0);
                row.put("successCount", 0);
                row.put("failureCount", 0);
                row.put("retryCount", 0);
                row.put("circuitOpenCount", 0);
                row.put("circuitOpen", false);
                row.put("lastStatus", null);
                row.put("lastLatencyMs", null);
                row.put("maxLatencyMs", null);
                row.put("lastError", null);
                row.put("lastCalledAt", null);
                row.put("observed", false);
            } else {
                synchronized (state) {
                    row.put("totalRequests", state.total);
                    row.put("successCount", state.success);
                    row.put("failureCount", state.failure);
                    row.put("retryCount", state.retries);
                    row.put("circuitOpenCount", state.circuitOpenCount);
                    row.put("circuitOpen", state.circuitOpen);
                    row.put("lastStatus", state.lastStatus);
                    row.put("lastLatencyMs", state.lastLatencyMs);
                    row.put("maxLatencyMs", state.maxLatencyMs);
                    row.put("lastError", state.lastError);
                    row.put("lastCalledAt", state.lastCalledAt);
                    row.put("observed", state.total > 0);
                }
            }
            rows.add(row);
        }
        return rows;
    }
}
