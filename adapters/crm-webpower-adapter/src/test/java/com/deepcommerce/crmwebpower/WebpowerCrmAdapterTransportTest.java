package com.deepcommerce.crmwebpower;

import com.deepcommerce.crmwebpoweradapter.adapter.WebpowerCrmAdapter;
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

class WebpowerCrmAdapterTransportTest {
    @Test
    void routesRequestsAndPropagatesUnavailability() throws Exception {
        try (var http = new AdapterHttpFixture()) {
            var adapter = new WebpowerCrmAdapter(WebClient.builder(), CircuitBreakerRegistry.ofDefaults(),
                    RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                    TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(8)).build()),
                    http.url());
            var payload = Map.<String, Object>of("orderNo", "ORD31");

            assertThat(adapter.syncContact("C31", payload)).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("POST", "/rest/contacts/C31", "ORD31");

            assertThat(adapter.queryContact("C31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/rest/contacts/C31");

            assertThat(adapter.queryTags("C31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("GET", "/rest/contacts/C31/tags");

            assertThat(adapter.deleteContact("C31")).isEqualTo(AdapterHttpFixture.RESPONSE);
            http.verify("DELETE", "/rest/contacts/C31");

            http.unavailable();
            assertThatThrownBy(() -> adapter.syncContact("C31", payload))
                    .isInstanceOfSatisfying(DcException.class,
                            ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.DOWNSTREAM_ERROR));
            http.verify("POST", "/rest/contacts/C31", "ORD31");
        }
    }
}
