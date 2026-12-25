package com.deepcommerce.platform.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * D-03 business SLO metrics shared across runtimes. All metrics are real counters/latency
 * gauges derived from runtime events (no synthetic values).
 */
@Component
public class BusinessSloMetrics {

    private final MeterRegistry registry;

    public BusinessSloMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void event(String domain, String outcome) {
        registry.counter("ce_business_events_total", "domain", domain == null ? "unknown" : domain,
            "outcome", outcome == null ? "unknown" : outcome).increment();
    }

    public void lag(String domain, long seconds) {
        registry.gauge("ce_business_lag_seconds", io.micrometer.core.instrument.Tags.of("domain", domain),
            Math.max(seconds, 0));
    }

    public double count(String domain, String outcome) {
        return registry.get("ce_business_events_total")
            .tags("domain", domain, "outcome", outcome).counter() == null ? 0.0
            : registry.get("ce_business_events_total").tags("domain", domain, "outcome", outcome).counter().count();
    }
}
