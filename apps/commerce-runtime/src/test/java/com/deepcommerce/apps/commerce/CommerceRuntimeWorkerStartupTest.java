package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = CommerceRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=commerce-runtime", "CE_COMMERCE_ROLE=commerce-worker",
                "spring.main.web-application-type=none"})
@ActiveProfiles("commerce-worker")
class CommerceRuntimeWorkerStartupTest extends CommerceRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("dispatcherServlet")).isFalse();
        assertThat(context.containsBean("checkoutOrderEndpoint")).isFalse();
        assertThat(context.containsBean("commerceOrderExportWorker")).isTrue();
        assertThat(context.containsBean("orderSearchReplayCommand")).isTrue();
    }
}
