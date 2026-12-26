package com.deepcommerce.addrtencent;

import com.deepcommerce.addrtencentadapter.adapter.TencentAddressAdapter;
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

class TencentAddressAdapterTransportTest {
    @Test
    void routesRequestsAndPropagatesUnavailability() throws Exception {
        try (var http = new AdapterHttpFixture()) {
            var adapter = new TencentAddressAdapter(WebClient.builder(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                    TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(8)).build()),
                    http.url(), "test-key");

            assertThat(adapter.geocode("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/ws/geocoder/v1", "address=ORD31");

            assertThat(adapter.suggest("ORD31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/ws/place/v1/suggestion", "keyword=ORD31");

            http.unavailable();
            assertThatThrownBy(() -> adapter.geocode("ORD31"))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("GET", "/ws/geocoder/v1", "address=ORD31");
        }
    }
}
