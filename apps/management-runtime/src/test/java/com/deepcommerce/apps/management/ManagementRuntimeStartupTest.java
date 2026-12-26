package com.deepcommerce.apps.management;

import com.deepcommerce.platform.RuntimeInfrastructure;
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

import static org.assertj.core.api.Assertions.assertThat;

abstract class ManagementRuntimeFixture extends RuntimeInfrastructure {
    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        configure(properties, "CE_MANAGEMENT");
    }

    @Autowired
    ApplicationContext context;

    void verifyBoundaries() {
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1"
                + " ORDER BY installed_rank", String.class)).containsExactly("1", "2", "3", "4", "5", "6", "7");
        for (String name : List.of("configEntryRepository", "auditLogRepository", "roleRepository")) {
            assertThat(context.containsBean(name)).as(name).isTrue();
        }
        for (String name : List.of("orderRepository", "cartRepository", "messageAuditRepository", "paymentRepository")) {
            assertThat(context.containsBean(name)).as(name).isFalse();
        }
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlq.domain.events")).isNotNull();
    }
}

@SpringBootTest(classes = ManagementRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=management-runtime", "spring.main.web-application-type=servlet"})
@ActiveProfiles("management-api")
class ManagementRuntimeApiStartupTest extends ManagementRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isInstanceOf(WebApplicationContext.class);
        var response = context.getBean(TestRestTemplate.class).getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }
}

@SpringBootTest(classes = ManagementRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=management-runtime", "spring.main.web-application-type=none"})
@ActiveProfiles("management-worker")
class ManagementRuntimeWorkerStartupTest extends ManagementRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("dispatcherServlet")).isFalse();
    }
}
