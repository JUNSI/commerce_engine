package com.deepcommerce.apps.commerce;

import com.deepcommerce.apps.commerce.ownership.CommerceOutboxRelayConfiguration;
import com.deepcommerce.apps.commerce.trace.CommerceInboxConfiguration;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.MigrationOnlyRunner;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.common.web.runtime.WorkerHeartbeat;
import com.deepcommerce.common.web.config.CorsConfig;
import com.deepcommerce.common.web.config.RuntimeBeanConflictDetector;
import com.deepcommerce.common.web.config.SecurityHeadersFilter;
import com.deepcommerce.common.web.exception.GlobalExceptionHandler;
import com.deepcommerce.common.web.config.WebCommonConfig;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.common.web.quota.TenantQuotaFilter;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.deepcommerce.platform.outbox.DomainOutboxPublisher;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.outbox.ScopeAwareOutboxCreationFactsProvider;
import com.deepcommerce.platform.outbox.OutboxWriter;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

@SpringBootApplication(
    scanBasePackages = {
        "com.deepcommerce.apps.commerce",
        "com.deepcommerce.cart.application",
        "com.deepcommerce.cart.adapter.web",
        "com.deepcommerce.cart.adapter.amqp"
    },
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
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerFactoryAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerMetricAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcMetadataConsulConfiguration"
    })
@EntityScan(basePackages = {
    "com.deepcommerce.apps.commerce",
    "com.deepcommerce.cart.domain.entity",
    "com.deepcommerce.cart.domain.ownership",
    "com.deepcommerce.order.domain.entity",
    "com.deepcommerce.order.domain.ownership",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.apps.commerce",
    "com.deepcommerce.cart.domain.repository",
    "com.deepcommerce.cart.domain.ownership",
    "com.deepcommerce.order.domain.repository",
    "com.deepcommerce.order.domain.ownership",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaAuditing
@EnableScheduling
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class,
        SiemAuditForwarder.class, OwnershipEnforcementFilter.class, TenantQuotaFilter.class, SecurityHeadersFilter.class, RuntimeBeanConflictDetector.class, GlobalExceptionHandler.class, CorsConfig.class, WebCommonConfig.class, OutboxWriter.class, DomainOutboxPublisher.class, CommerceInboxConfiguration.class, CommerceOutboxRelayConfiguration.class,
        com.deepcommerce.common.web.idempotency.IdempotentAspect.class, WorkerHeartbeat.class, com.deepcommerce.platform.metrics.PlatformMessagingMetrics.class, com.deepcommerce.platform.metrics.BusinessSloMetrics.class})
public class CommerceRuntimeApplication {
    private static final String CONFIG_NAME = "commerce-runtime";
    private static final String OWNER = "commerce";
    private static final String LABEL = "Commerce runtime";
    private static final String API_PROFILE = "commerce-api";
    private static final String WORKER_PROFILE = "commerce-worker";

    public static void main(String[] args) {
        if (MigrationOnlyRunner.shouldRun()) {
            MigrationOnlyRunner.run(OWNER);
            return;
        }
        var application = application();
        application.setKeepAlive(true);
        application.run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardCommerceRuntimeSettings(Environment environment) {
        return factory -> {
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
    OutboxCreationFactsProvider commerceOutboxCreationFactsProvider(
            @Value("${spring.application.name:commerce-runtime}") String sourceService) {
        return new ScopeAwareOutboxCreationFactsProvider(sourceService);
    }

    @Bean
    @ConditionalOnProperty(name = "ce.db.migration.enabled", havingValue = "true", matchIfMissing = true)
    FlywayMigrationInitializer commerceMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare(OWNER, dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    @ConditionalOnProperty(name = "ce.rabbit.topology.enabled", havingValue = "true", matchIfMissing = true)
    RabbitAdmin commerceTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
