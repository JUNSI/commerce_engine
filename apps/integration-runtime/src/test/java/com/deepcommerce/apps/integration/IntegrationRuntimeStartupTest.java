package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.DiscrepancyRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.ClassUtils;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = IntegrationRuntimeApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class IntegrationRuntimeStartupTest extends AbstractIntegrationTest {
    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Test
    void startsWithOwnedTransportSchemaAndBroker() {
        assertThat(context.getBean(MessageAuditRepository.class).count()).isZero();
        assertThat(context.getBean(DiscrepancyRepository.class).count()).isZero();
        assertThat(context.getBean(ReconciliationTaskRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("integration");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(3);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.integration")).isNotNull();

        var health = http.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void otherApplicationsCannotInstallRepositoriesIntoTheTransportRuntime() {
        for (String bean : new String[]{
                "orderRepository",
                "paymentRepository",
                "configEntryRepository",
                "fieldMappingRepository",
                "adapterRegistry",
                "omsCallbackController"
        }) {
            assertThat(context.containsBean(bean)).as("bean %s", bean).isFalse();
        }
        for (String repository : new String[]{
                "com.deepcommerce.order.domain.repository.OrderRepository",
                "com.deepcommerce.payment.domain.repository.PaymentRepository",
                "com.deepcommerce.configuration.domain.repository.ConfigEntryRepository",
                "com.deepcommerce.paywechatadapter.adapter.WechatPayAdapter"
        }) {
            assertThat(ClassUtils.isPresent(repository, getClass().getClassLoader()))
                    .as("class %s", repository).isFalse();
        }
    }
}
