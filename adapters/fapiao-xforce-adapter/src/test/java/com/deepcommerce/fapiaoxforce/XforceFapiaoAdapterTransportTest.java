package com.deepcommerce.fapiaoxforce;

import com.deepcommerce.fapiaoxforceadapter.adapter.XforceFapiaoAdapter;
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

class XforceFapiaoAdapterTransportTest {
    @Test
    void routesRequestsAndPropagatesUnavailability() throws Exception {
        try (var http = new AdapterHttpFixture()) {
            var adapter = new XforceFapiaoAdapter(WebClient.builder(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                    TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(8)).build()),
                    http.url());
            var payload = Map.<String, Object>of("orderNo", "ORD31");

            assertThat(adapter.issueFapiao(payload)).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/invoice/issue", "ORD31");

            assertThat(adapter.queryFapiao("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/api/invoice/query", "serialNo=ORD31");

            assertThat(adapter.redFlush("ORD31", "returned")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/api/invoice/red", "ORD31");

            http.unavailable();
            assertThatThrownBy(() -> adapter.issueFapiao(payload))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("POST", "/api/invoice/issue", "ORD31");
        }
    }
}
