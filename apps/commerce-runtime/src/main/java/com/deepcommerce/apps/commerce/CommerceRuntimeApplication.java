package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.ApplicationRuntimeSettings;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.deepcommerce.scheduler.config.ShedLockConfig;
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
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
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
                "org.springframework.boot.autoconfigure.data.mongo.MongoReactiveDataAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.mongo.MongoRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.mongo.MongoReactiveRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration",
                "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchClientAutoConfiguration",
                "org.springframework.boot.autoconfigure.elasticsearch.ReactiveElasticsearchClientAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.elasticsearch.ReactiveElasticsearchRepositoriesAutoConfiguration"
        })
@EntityScan(basePackages = {
        "com.deepcommerce.apps.commerce.ownership",
        "com.deepcommerce.address.domain.entity",
        "com.deepcommerce.campaign.domain.entity",
        "com.deepcommerce.care.domain.entity",
        "com.deepcommerce.cart.domain.entity",
        "com.deepcommerce.cart.domain.ownership",
        "com.deepcommerce.catalog.domain.entity",
        "com.deepcommerce.compliance.domain.entity",
        "com.deepcommerce.customer.domain.entity",
        "com.deepcommerce.delivery.domain.entity",
        "com.deepcommerce.detection.domain.entity",
        "com.deepcommerce.fapiao.domain.entity",
        "com.deepcommerce.importexport.domain.entity",
        "com.deepcommerce.inventory.domain.entity",
        "com.deepcommerce.notification.domain.entity",
        "com.deepcommerce.order.domain.entity",
        "com.deepcommerce.order.domain.ownership",
        "com.deepcommerce.referential.domain.entity",
        "com.deepcommerce.retaildocument.domain.entity",
        "com.deepcommerce.scheduler.domain.entity",
        "com.deepcommerce.store.domain.entity",
        "com.deepcommerce.subscription.domain.entity",
        "com.deepcommerce.saga.domain",
        "com.deepcommerce.platform.consumer",
        "com.deepcommerce.platform.dlq",
        "com.deepcommerce.platform.idempotency",
        "com.deepcommerce.platform.outbox"
})
@EnableJpaRepositories(basePackages = {
        "com.deepcommerce.apps.commerce.ownership",
        "com.deepcommerce.address.domain.repository",
        "com.deepcommerce.campaign.domain.repository",
        "com.deepcommerce.care.domain.repository",
        "com.deepcommerce.cart.domain.repository",
        "com.deepcommerce.cart.domain.ownership",
        "com.deepcommerce.catalog.domain.repository",
        "com.deepcommerce.compliance.domain.repository",
        "com.deepcommerce.customer.domain.repository",
        "com.deepcommerce.delivery.domain.repository",
        "com.deepcommerce.detection.domain.repository",
        "com.deepcommerce.fapiao.domain.repository",
        "com.deepcommerce.importexport.domain.repository",
        "com.deepcommerce.inventory.domain.repository",
        "com.deepcommerce.notification.domain.repository",
        "com.deepcommerce.order.domain.repository",
        "com.deepcommerce.order.domain.ownership",
        "com.deepcommerce.referential.domain.repository",
        "com.deepcommerce.retaildocument.domain.repository",
        "com.deepcommerce.scheduler.domain.repository",
        "com.deepcommerce.store.domain.repository",
        "com.deepcommerce.subscription.domain.repository",
        "com.deepcommerce.saga.domain.repository",
        "com.deepcommerce.platform.consumer",
        "com.deepcommerce.platform.dlq",
        "com.deepcommerce.platform.idempotency",
        "com.deepcommerce.platform.outbox"
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class,
        com.deepcommerce.platform.consumer.InboxProcessor.class,
        com.deepcommerce.platform.outbox.OutboxWriter.class})
public class CommerceRuntimeApplication {
    private static final String CONFIG_NAME = "commerce-runtime";
    private static final String OWNER = "commerce";
    private static final String LABEL = "Commerce runtime";
    private static final String API_PROFILE = "commerce-api";
    private static final String WORKER_PROFILE = "commerce-worker";

    public static void main(String[] args) {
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
            ApplicationRuntimeSettings.validate(environment, LABEL, CONFIG_NAME, OWNER);
            var activeProfiles = List.of(environment.getActiveProfiles());
            boolean api = activeProfiles.contains(API_PROFILE);
            boolean worker = activeProfiles.contains(WORKER_PROFILE);
            if (api == worker) {
                throw new IllegalStateException(LABEL + " requires exactly one role: " + API_PROFILE + " or " + WORKER_PROFILE);
            }
            ApplicationRuntimeSettings.requireSetting(environment, LABEL, "spring.main.web-application-type",
                    api ? "servlet" : "none");
        };
    }

    @Bean
    FlywayMigrationInitializer commerceMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare(OWNER, dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    RabbitAdmin commerceTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }

    @Configuration(proxyBeanMethods = false)
    @Profile(WORKER_PROFILE)
    @Import({ShedLockConfig.class, com.deepcommerce.platform.config.OutboxRelayConfiguration.class})
    static class WorkerSchedulingConfiguration {
    }
}
