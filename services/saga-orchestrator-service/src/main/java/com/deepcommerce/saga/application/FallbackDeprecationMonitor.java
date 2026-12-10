package com.deepcommerce.saga.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Component
public class FallbackDeprecationMonitor {
    private final AtomicLong fallbackCount = new AtomicLong(0);

    public void recordFallback(String sagaKey, String stepName, String actionType) {
        long count = fallbackCount.incrementAndGet();
        log.warn("[FALLBACK-DEPRECATED] saga={} step={} action={} total={}. " +
                 "Fallback will be removed in a future release. Replace with compensation or pre-validation.",
                 sagaKey, stepName, actionType, count);
        // TODO: emit metrics to monitoring system (Prometheus/Grafana)
    }

    public long getFallbackCount() {
        return fallbackCount.get();
    }
}
