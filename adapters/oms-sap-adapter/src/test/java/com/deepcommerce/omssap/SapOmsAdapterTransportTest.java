package com.deepcommerce.omssap;

import com.deepcommerce.omssapadapter.adapter.SapOmsAdapter;
import com.deepcommerce.platform.AdapterHttpFixture;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SapOmsAdapterTransportTest {
    @Test
    void routesRequestsAndPropagatesUnavailability() throws Exception {
        try (var http = new AdapterHttpFixture()) {
            var adapter = new SapOmsAdapter(WebClient.builder(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                    TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(8)).build()),
                    http.url());
            var payload = Map.<String, Object>of("orderNo", "ORD31");

            assertThat(adapter.handoff(payload)).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/salesorder/create", "ORD31");

            assertThat(adapter.queryStatus("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/api/salesorder/status", "orderNo=ORD31");

            assertThat(adapter.allocate("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/salesorder/allocate", "ORD31");

            assertThat(adapter.ship("ORD31", "TRACK31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/salesorder/ship", "TRACK31");

            assertThat(adapter.returnOrder("ORD31", "damaged")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/salesorder/return", "ORD31");

            assertThat(adapter.cancel("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/salesorder/cancel", "ORD31");

            http.unavailable();
            assertThatThrownBy(() -> adapter.handoff(payload))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("POST", "/api/salesorder/create", "ORD31");
        }
    }
}
