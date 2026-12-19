package com.deepcommerce.apps.management;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.common.web.quota.TenantQuotaFilter;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import org.flywaydb.core.Flyway;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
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
        classes = com.deepcommerce.configuration.UconfigurationApplication.class))
@EntityScan(basePackages = {
    "com.deepcommerce.configuration.domain.entity",
    "com.deepcommerce.adminbff.domain.entity"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.configuration.domain.repository"
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class, SiemAuditForwarder.class, OwnershipEnforcementFilter.class,
        TenantQuotaFilter.class})
public class ManagementRuntimeApplication {
    private static final String CONFIG_NAME = "management-runtime";
    private static final String OWNER = "management";
    private static final String LABEL = "Management runtime";
    private static final String API_PROFILE = "management-api";
    private static final String WORKER_PROFILE = "management-worker";

    public static void main(String[] args) {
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
    FlywayMigrationInitializer managementMigration(DataSource dataSource) {
        // Management owns its application schema. The shared platform location
        // also contains V2__outbox.sql, so loading both locations would collide
        // with management's V2__policy_releases.sql. Management V2 includes the
        // idempotent outbox tables needed by the runtime.
        var migration = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/ce-application/management")
                .baselineOnMigrate(true)
                .validateOnMigrate(true)
                .outOfOrder(false)
                .load();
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
