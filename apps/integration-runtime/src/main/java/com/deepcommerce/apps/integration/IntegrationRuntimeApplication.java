package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.ReconciliationTask;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import java.util.List;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.ApplicationRuntimeSettings;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import javax.sql.DataSource;
import java.util.Map;

@SpringBootApplication(
    exclude = {FlywayAutoConfiguration.class, CommonPersistenceAutoConfiguration.class,
               CommonEventAutoConfiguration.class, CommonWebAutoConfiguration.class},
    excludeName = {
        "org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration",
        "org.springframework.boot.autoconfigure.mongo.MongoReactiveAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.mongo.MongoReactiveRepositoriesAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration"
    })
@EntityScan(basePackageClasses = {
        MessageAudit.class,
        ReconciliationTask.class,
        ConsumedEvent.class,
        DeadLetterEvent.class,
        IdempotencyRecord.class,
        OutboxEvent.class
})
@EnableJpaRepositories(basePackageClasses = {
        MessageAuditRepository.class,
        ReconciliationTaskRepository.class,
        ConsumedEventRepository.class,
        DeadLetterRepository.class,
        IdempotencyRecordRepository.class,
        OutboxEventRepository.class
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class})
public class IntegrationRuntimeApplication {
    private static final String CONFIG_NAME = "integration-runtime";
    private static final String LABEL = "Integration runtime";
    private static final String API_PROFILE = "integration-api";
    private static final String WORKER_PROFILE = "integration-worker";

    public static void main(String[] args) {
        var application = application();
        application.setKeepAlive(true);
        application.run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(IntegrationRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardIntegrationRuntimeSettings(Environment environment) {
        return factory -> {
            ApplicationRuntimeSettings.validateSchema(environment, LABEL);
            var activeProfiles = List.of(environment.getActiveProfiles());
            boolean api = activeProfiles.contains(API_PROFILE);
            boolean worker = activeProfiles.contains(WORKER_PROFILE);
            if (api == worker) {
                throw new IllegalStateException(LABEL + " requires exactly one role: " + API_PROFILE + " or " + WORKER_PROFILE);
            }
            String expectedWebAppType = api ? "servlet" : "none";
            String actual = environment.getProperty("spring.main.web-application-type");
            if (!expectedWebAppType.equals(actual)) {
                throw new IllegalStateException(LABEL + " profile " + (api ? API_PROFILE : WORKER_PROFILE)
                        + " requires spring.main.web-application-type=" + expectedWebAppType);
            }
        };
    }

    @Bean
    FlywayMigrationInitializer integrationMigration(DataSource dataSource) {
        return new FlywayMigrationInitializer(new ApplicationMigrationComposer().prepare("integration", dataSource));
    }

    @Bean(initMethod = "initialize")
    RabbitAdmin integrationTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
