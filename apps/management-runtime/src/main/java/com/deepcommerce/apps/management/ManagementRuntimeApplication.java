package com.deepcommerce.apps.management;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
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
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.MigrationOnlyRunner;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import javax.sql.DataSource;
import java.util.List;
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
@ComponentScan(
    basePackages = {"com.deepcommerce.apps.management", "com.deepcommerce.configuration"},
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = {
            com.deepcommerce.configuration.UconfigurationApplication.class,
            com.deepcommerce.configuration.application.service.ApprovalService.class,
            com.deepcommerce.configuration.application.service.CanaryEvaluator.class,
            com.deepcommerce.configuration.application.service.ConfigurationService.class
        }))
@EntityScan(basePackages = {
    "com.deepcommerce.configuration.domain.entity",
    "com.deepcommerce.apps.management"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.configuration.domain.repository",
    "com.deepcommerce.apps.management"
}, excludeFilters = @ComponentScan.Filter(
    type = FilterType.ASSIGNABLE_TYPE,
    classes = {
        com.deepcommerce.configuration.domain.repository.ApprovalChainRepository.class,
        com.deepcommerce.configuration.domain.repository.ApprovalInstanceRepository.class,
        com.deepcommerce.configuration.domain.repository.ApprovalStepRepository.class,
        com.deepcommerce.configuration.domain.repository.ComplianceRuleRepository.class,
        com.deepcommerce.configuration.domain.repository.ConfigEntryRepository.class,
        com.deepcommerce.configuration.domain.repository.ConfigHistoryRepository.class,
        com.deepcommerce.configuration.domain.repository.FeatureFlagRepository.class
    }))
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class, SiemAuditForwarder.class, OwnershipEnforcementFilter.class,
        TenantQuotaFilter.class, SecurityHeadersFilter.class, RuntimeBeanConflictDetector.class, GlobalExceptionHandler.class, CorsConfig.class, WebCommonConfig.class, WorkerHeartbeat.class, com.deepcommerce.platform.metrics.PlatformMessagingMetrics.class, com.deepcommerce.platform.metrics.BusinessSloMetrics.class})
public class ManagementRuntimeApplication {
    private static final String CONFIG_NAME = "management-runtime";
    private static final String OWNER = "management";
    private static final String LABEL = "Management runtime";
    private static final String API_PROFILE = "management-api";
    private static final String WORKER_PROFILE = "management-worker";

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
        var application = new SpringApplication(ManagementRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardManagementRuntimeSettings(Environment environment) {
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
    @ConditionalOnProperty(name = "ce.db.migration.enabled", havingValue = "true", matchIfMissing = true)
    FlywayMigrationInitializer managementMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare(OWNER, dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean
    RabbitAdmin managementTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
