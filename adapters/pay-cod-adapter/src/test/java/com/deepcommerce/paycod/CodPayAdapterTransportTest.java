package com.deepcommerce.paycod;

import com.deepcommerce.paycodadapter.adapter.CodPayAdapter;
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

class CodPayAdapterTransportTest {
    @Test
    void rejectsUnavailablePaymentAndRefund() throws Exception {
        try (var http = new AdapterHttpFixture()) {
            var adapter = new CodPayAdapter(WebClient.builder(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                    TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(8)).build()),
                    http.url());
            var payload = Map.<String, Object>of("orderNo", "ORD31");

            http.unavailable();
            assertThatThrownBy(() -> adapter.createPayment(payload))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("POST", "/api/cod/confirm", "ORD31");

            assertThatThrownBy(() -> adapter.refund(payload))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("POST", "/api/cod/refund", "ORD31");
        }
    }
}
