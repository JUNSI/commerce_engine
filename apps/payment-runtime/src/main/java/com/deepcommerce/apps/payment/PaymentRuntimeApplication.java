package com.deepcommerce.apps.payment;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import javax.sql.DataSource;
import java.util.Map;

/** Payment's persistence and broker assembly. Payment commands are wired by their own P0 tasks. */
@SpringBootApplication(exclude = {FlywayAutoConfiguration.class, CommonPersistenceAutoConfiguration.class,
        CommonEventAutoConfiguration.class, CommonWebAutoConfiguration.class,
        MongoAutoConfiguration.class, MongoDataAutoConfiguration.class, MongoRepositoriesAutoConfiguration.class,
        RedisAutoConfiguration.class, RedisRepositoriesAutoConfiguration.class})
@EntityScan(basePackageClasses = {Payment.class, MessageAudit.class, IdempotencyRecord.class,
        OutboxEvent.class, ConsumedEvent.class, DeadLetterEvent.class})
@EnableJpaRepositories(basePackageClasses = {PaymentRepository.class, MessageAuditRepository.class,
        IdempotencyRecordRepository.class, OutboxEventRepository.class, ConsumedEventRepository.class,
        DeadLetterRepository.class})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class})
public class PaymentRuntimeApplication {
    public static void main(String[] args) {
        application().run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(PaymentRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", "payment-runtime"));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardPaymentRuntimeSettings(Environment environment) {
        return factory -> {
            requireSetting(environment, "spring.config.name", "payment-runtime");
            requireSetting(environment, "spring.application.name", "payment");
            requireSetting(environment, "spring.jpa.hibernate.ddl-auto", "validate");
            requireSetting(environment, "spring.sql.init.mode", "never");
            requireSetting(environment, "grpc.server.port", "-1");
            requireSetting(environment, "spring.jpa.generate-ddl", "false", "false");
            requireSetting(environment, "spring.main.allow-bean-definition-overriding", "false", "false");
            var jpaOptions = Binder.get(environment)
                    .bind("spring.jpa.properties", Bindable.mapOf(String.class, String.class))
                    .orElse(Map.of());
            for (String property : new String[]{"hibernate.hbm2ddl.auto", "hibernate.default_catalog",
                    "hibernate.default_schema", "jakarta.persistence.schema-generation.database.action",
                    "jakarta.persistence.schema-generation.scripts.action",
                    "javax.persistence.schema-generation.database.action",
                    "javax.persistence.schema-generation.scripts.action"}) {
                if (jpaOptions.containsKey(property)) {
                    throw new IllegalStateException("Payment runtime forbids setting spring.jpa.properties." + property);
                }
            }
            if (environment.containsProperty("grpc.server.in-process-name")) {
                throw new IllegalStateException("Payment runtime forbids setting grpc.server.in-process-name");
            }
        };
    }

    private static void requireSetting(Environment environment, String property, String expected) {
        requireSetting(environment, property, expected, "");
    }

    private static void requireSetting(Environment environment, String property, String expected, String fallback) {
        if (!expected.equals(environment.getProperty(property, fallback))) {
            throw new IllegalStateException("Payment runtime requires " + property + "=" + expected);
        }
    }

    @Bean
    FlywayMigrationInitializer paymentMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare("payment", dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    RabbitAdmin paymentTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        // One synchronous declaration at startup. Incompatible existing exchanges
        // fail the start and require explicit operator handling.
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
