package com.deepcommerce.apps.commerce;

import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.store.domain.repository.StoreRepository;
import jakarta.persistence.EntityManagerFactory;
import net.javacrumbs.shedlock.core.LockProvider;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.util.ClassUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class CommerceRuntimeStartupTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("commerce_runtime_control");

    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void apiAndWorkerShareOnlyTheCommerceSchemaAndActivateDifferentInfrastructure() throws Exception {
        try (var api = start("commerce-api"); var worker = start("commerce-worker")) {
            verifyCommercePersistenceAndBroker(api);
            verifyCommercePersistenceAndBroker(worker);
            assertThat(api.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
            assertThat(api.getBeansOfType(LockProvider.class)).isEmpty();
            assertThat(worker.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).hasSize(1);
            assertThat(worker.getBeansOfType(LockProvider.class)).hasSize(1);
            assertThat(worker).isNotInstanceOf(WebServerApplicationContext.class);

            assertThat(api).isInstanceOf(ServletWebServerApplicationContext.class);
            int port = ((ServletWebServerApplicationContext) api).getWebServer().getPort();
            assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(200);
            assertThat(get(port, "/api/v1/orders").statusCode()).isEqualTo(404);
        }
    }

    private void verifyCommercePersistenceAndBroker(ConfigurableApplicationContext context) {
        assertThat(context.getBean(OrderRepository.class).count()).isZero();
        assertThat(context.getBean(StoreRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        assertThat(context.getBean(EntityManagerFactory.class).getMetamodel().getEntities())
                .allSatisfy(entity -> assertThat(entity.getJavaType().getPackageName())
                        .doesNotStartWith("com.deepcommerce.payment")
                        .doesNotStartWith("com.deepcommerce.adminbff")
                        .doesNotStartWith("com.deepcommerce.configuration")
                        .doesNotStartWith("com.deepcommerce.adapterframework"));
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("commerce");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(21);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.commerce")).isNotNull();
        assertThat(context.containsBean("orderController")).isFalse();
        assertThat(context.containsBean("schedulerEngine")).isFalse();
        assertThat(context.containsBean("outboxRelayPoller")).isFalse();
        assertThat(context.containsBean("mongoClient")).isFalse();
        assertThat(context.containsBean("redisConnectionFactory")).isFalse();
        assertThat(context.containsBean("elasticsearchClient")).isFalse();
    }

    @Test
    void commerceArtifactHasNoPaymentOrAdminApplicationCode() {
        assertThat(ClassUtils.isPresent("com.deepcommerce.payment.PaymentApplication", getClass().getClassLoader()))
                .isFalse();
        assertThat(ClassUtils.isPresent("com.deepcommerce.adminbff.AdminBffApplication", getClass().getClassLoader()))
                .isFalse();
    }

    private ConfigurableApplicationContext start(String role) {
        return CommerceRuntimeApplication.application().run(
                "--CE_COMMERCE_ROLE=" + role, "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.rabbitmq.host=" + rabbit.getHost(),
                "--spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbit.getAdminPassword());
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
