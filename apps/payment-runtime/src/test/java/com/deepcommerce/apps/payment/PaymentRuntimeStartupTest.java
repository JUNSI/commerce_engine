package com.deepcommerce.apps.payment;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.domain.repository.FieldMappingRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.DiscrepancyRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.paywechatadapter.adapter.WechatPayAdapter;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.mongodb.client.MongoClient;
import com.rabbitmq.client.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PaymentRuntimeStartupTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("payment_runtime_control");

    @Container
    static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    private String virtualHost;

    @BeforeEach
    void createDisposableVhost() throws Exception {
        virtualHost = "payment-control-" + UUID.randomUUID();
        assertThat(rabbit.execInContainer("rabbitmqctl", "add_vhost", virtualHost).getExitCode()).isZero();
        assertThat(rabbit.execInContainer("rabbitmqctl", "set_permissions", "-p", virtualHost,
                rabbit.getAdminUsername(), ".*", ".*", ".*").getExitCode()).isZero();
    }

    @Test
    void startsWithOwnedSchemaAndBrokerWithoutLegacyControllersOrGovernanceRepositories() throws Exception {
        for (int start = 0; start < 2; start++) {
            try (var context = start()) {
                assertThat(context.getEnvironment().getProperty("spring.application.name")).isEqualTo("payment");
                assertThat(context.getBean(PaymentRepository.class).count()).isZero();
                assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
                assertThat(context.getBean(MessageAuditRepository.class).count()).isZero();
                assertThat(context.getBeansOfType(FieldMappingRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(DiscrepancyRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(ReconciliationTaskRepository.class)).isEmpty();
                assertThat(context.getBeansOfType(WechatPayAdapter.class)).isEmpty();
                assertThat(context.getBeansOfType(MongoClient.class)).isEmpty();
                assertThat(context.getBeansOfType(RedisConnectionFactory.class)).isEmpty();
                assertThat(context.containsBean("paymentApplication")).isFalse();
                assertThat(context.containsBean("paymentController")).isFalse();
                assertThat(context.containsBean("outboxRelayPoller")).isFalse();
                var jdbc = context.getBean(JdbcTemplate.class);
                assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("payment");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(3);
                try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
                    channel.exchangeDeclarePassive("domain.events.dlx");
                    channel.queueDeclarePassive("dlx.payment");
                }
                int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
                assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(200);
                assertThat(get(port, "/api/v1/payments").statusCode()).isEqualTo(404);
                assertThat(get(port, "/callbacks/wechat/notify").statusCode()).isEqualTo(404);
            }
        }
    }

    @Test
    void refusesAnIncompatibleExistingDeadLetterExchangeDuringStartup() throws Exception {
        try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare("domain.events.dlx", "direct", true);
        }
        assertThatThrownBy(() -> {
            try (var ignored = start()) {
                throw new AssertionError("The runtime must not start on an incompatible exchange");
            }
        }).hasStackTraceContaining("PRECONDITION_FAILED").hasStackTraceContaining("inequivalent arg 'type'");
        try (var connection = broker().newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare("domain.events.dlx", "direct", true);
        }
    }

    @Test
    void unsafeLegacySettingsFailBeforeAttemptingADataSourceConnection() {
        for (String override : new String[]{"spring.config.name=application",
                "spring.jpa.hibernate.ddl-auto=update",
                "spring.sql.init.mode=always", "spring.main.allow-bean-definition-overriding=true",
                "spring.main.lazy-initialization=true",
                "spring.jpa.properties.hibernate.hbm2ddl.auto=create",
                "spring.jpa.properties.hibernate.default_catalog=legacy_db",
                "spring.jpa.properties.jakarta.persistence.schema-generation.database.action=drop-and-create",
                "grpc.server.port=19082"}) {
            String property = override.substring(0, override.indexOf('='));
            assertThatThrownBy(() -> {
                try (var ignored = PaymentRuntimeApplication.application().run("--server.port=0",
                        "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database", "--" + override)) {
                    throw new AssertionError("Unsafe runtime settings must prevent startup");
                }
            }).hasStackTraceContaining("Payment runtime").hasStackTraceContaining(property);
        }
    }

    @Test
    void bracketNotationForNativeJpaPropertiesIsAlsoRejected() {
        assertThatThrownBy(() -> {
            try (var ignored = PaymentRuntimeApplication.application().run("--server.port=0",
                    "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database",
                    "--spring.jpa.properties[hibernate.hbm2ddl.auto]=create")) {
                throw new AssertionError("Unsafe native Hibernate settings must prevent startup");
            }
        }).hasStackTraceContaining("Payment runtime forbids setting spring.jpa.properties.hibernate.hbm2ddl.auto");
    }

    private ConfigurableApplicationContext start() {
        return PaymentRuntimeApplication.application().run(
                "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.rabbitmq.host=" + rabbit.getHost(),
                "--spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                "--spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbit.getAdminPassword(),
                "--spring.rabbitmq.virtual-host=" + virtualHost);
    }

    private ConnectionFactory broker() {
        var factory = new ConnectionFactory();
        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());
        factory.setVirtualHost(virtualHost);
        return factory;
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(java.time.Duration.ofSeconds(5)).GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
