package com.deepcommerce.apps.integration;

import com.deepcommerce.platform.RuntimeInfrastructure;
import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

abstract class IntegrationRuntimeFixture extends RuntimeInfrastructure {
    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        configure(properties, "CE_INTEGRATION");
    }

    @Autowired
    ApplicationContext context;

    void verifyBoundaries() throws ClassNotFoundException {
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("integration");
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.integration")).isNotNull();
        for (String name : List.of("orderRepository", "paymentRepository", "configEntryRepository",
                "fieldMappingRepository", "omsCallbackController")) {
            assertThat(context.containsBean(name)).as(name).isFalse();
        }
        for (String vendor : List.of("Baison", "Baozun", "Custom", "Sap")) {
            Class<?> type = Class.forName("com.deepcommerce.oms" + vendor.toLowerCase(Locale.ROOT)
                    + "adapter.adapter." + vendor + "OmsAdapter", false, context.getClassLoader());
            assertThat(context.getBeansOfType(type)).as(vendor).isEmpty();
        }
    }
}

@SpringBootTest(classes = IntegrationRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=integration-runtime", "spring.main.web-application-type=servlet"})
@ActiveProfiles("integration-api")
class IntegrationRuntimeApiStartupTest extends IntegrationRuntimeFixture {
    @Test
    void contextLoads() throws ClassNotFoundException {
        verifyBoundaries();
        var response = context.getBean(TestRestTemplate.class).getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void persistsFullTransportPayloads() {
        var repo = context.getBean(MessageAuditRepository.class);
        var audit = new MessageAudit();
        audit.setVendor("synthetic");
        audit.setBizKey("audit-test");
        audit.setDirection("OUT");
        audit.setPayload("x".repeat(131072));
        audit.setResponsePayload("确认".repeat(65536));
        var id = repo.saveAndFlush(audit).getId();
        var copy = repo.findById(id).orElseThrow();
        assertThat(copy.getPayload()).isEqualTo(audit.getPayload());
        assertThat(copy.getResponsePayload()).isEqualTo(audit.getResponsePayload());
    }

    @Test
    void mapsStringOutcomesWithoutRewritingInboxHistory() {
        var inbox = context.getBean(ConsumedEventRepository.class);
        for (var outcome : ConsumedEvent.InboxOutcome.values()) {
            var event = new ConsumedEvent();
            event.setHandlerName("test");
            event.setTenantId("test");
            event.setEventId("sample-" + outcome);
            event.setEventType("test");
            event.setOutcome(outcome);
            var id = inbox.saveAndFlush(event).getId();
            assertThat(inbox.findById(id).orElseThrow().getOutcome()).isEqualTo(outcome);
        }
    }
}

@SpringBootTest(classes = IntegrationRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=integration-runtime", "spring.main.web-application-type=none"})
@ActiveProfiles("integration-worker")
class IntegrationRuntimeWorkerStartupTest extends IntegrationRuntimeFixture {
    @Test
    void contextLoads() throws ClassNotFoundException {
        verifyBoundaries();
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("dispatcherServlet")).isFalse();
    }
}
