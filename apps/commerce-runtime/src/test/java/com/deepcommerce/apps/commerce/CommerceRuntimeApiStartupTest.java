package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = CommerceRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=commerce-runtime", "spring.main.web-application-type=servlet"})
@ActiveProfiles("commerce-api")
class CommerceRuntimeApiStartupTest extends CommerceRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context.getBeansOfType(com.deepcommerce.platform.outbox.OutboxWriter.class)).hasSize(1);
        assertThat(context.getBeansOfType(com.deepcommerce.platform.outbox.OutboxRelayPoller.class)).isEmpty();
        assertThat(context).isInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("commerceOrderExportWorker")).isFalse();
        assertThat(context.containsBean("orderSearchReplayCommand")).isFalse();
        // A runtime without a verified checkout writer must not acknowledge an order.
        var mappings = context.getBean("requestMappingHandlerMapping",
                org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        assertThat(mappings.getHandlerMethods().keySet()).noneMatch(mapping ->
                mapping.getPatternValues().contains("/api/v1/orders")
                && (mapping.getMethodsCondition().isEmpty() || mapping.getMethodsCondition().getMethods()
                        .contains(org.springframework.web.bind.annotation.RequestMethod.POST)));
        var response = context.getBean(TestRestTemplate.class).getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }
}
