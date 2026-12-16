package com.deepcommerce.apps.payment;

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

abstract class PaymentRuntimeFixture extends RuntimeInfrastructure {
    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        configure(properties, "CE_PAYMENT");
    }

    @Autowired
    ApplicationContext context;

    void verifyBoundaries() {
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1"
                + " ORDER BY installed_rank", String.class)).containsExactly("1", "4", "8");
        for (String name : List.of("paymentRepository", "refundRepository", "paymentTransactionRepository",
                "paymentRuleRepository", "reconciliationRecordRepository")) {
            assertThat(context.containsBean(name)).as(name).isTrue();
        }
        for (String name : List.of("orderRepository", "cartRepository", "messageAuditRepository", "configEntryRepository")) {
            assertThat(context.containsBean(name)).as(name).isFalse();
        }
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlq.domain.events")).isNotNull();
    }
}

@SpringBootTest(classes = PaymentRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=payment-runtime", "spring.main.web-application-type=servlet"})
@ActiveProfiles("payment-api")
class PaymentRuntimeApiStartupTest extends PaymentRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isInstanceOf(WebApplicationContext.class);
        var response = context.getBean(TestRestTemplate.class).getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }
}

@SpringBootTest(classes = PaymentRuntimeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=payment-runtime", "spring.main.web-application-type=none"})
@ActiveProfiles("payment-worker")
class PaymentRuntimeWorkerStartupTest extends PaymentRuntimeFixture {
    @Test
    void contextLoads() {
        verifyBoundaries();
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(context.containsBean("dispatcherServlet")).isFalse();
    }
}
