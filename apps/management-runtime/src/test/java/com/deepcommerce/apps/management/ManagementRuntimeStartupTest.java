package com.deepcommerce.apps.management;

import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.permission.RoleRepository;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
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

@SpringBootTest(classes = ManagementRuntimeApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class ManagementRuntimeStartupTest extends AbstractIntegrationTest {
    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Test
    void startsWithOwnedGovernanceSchemaAndBroker() {
        assertThat(context.getBean(AuditLogRepository.class).count()).isZero();
        assertThat(context.getBean(RoleRepository.class).count()).isZero();
        assertThat(context.getBean(ConfigEntryRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("management");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(3);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.management")).isNotNull();

        var health = http.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
        assertThat(http.getForEntity("/admin/api/v1/orders", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(context.getBeanNamesForType(org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class))
                .isEmpty();
    }

    @Test
    void otherApplicationsCannotInstallRepositoriesIntoTheGovernanceRuntime() {
        for (String bean : new String[]{
                "orderRepository",
                "paymentRepository",
                "adapterRepository",
                "approvalRepository",
                "fieldMappingRepository",
                "adminController"
        }) {
            assertThat(context.containsBean(bean)).as("bean %s", bean).isFalse();
        }
        for (String repository : new String[]{
                "com.deepcommerce.order.domain.repository.OrderRepository",
                "com.deepcommerce.payment.domain.repository.PaymentRepository",
                "com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository"
        }) {
            assertThat(ClassUtils.isPresent(repository, getClass().getClassLoader()))
                    .as("class %s", repository).isFalse();
        }
    }
}
