package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.ApplicationRuntimeSettings;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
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
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerFactoryAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcServerMetricAutoConfiguration",
        "net.devh.boot.grpc.server.autoconfigure.GrpcMetadataConsulConfiguration"
    })
@EntityScan(basePackages = {
    "com.deepcommerce.apps.commerce.ownership",
    "com.deepcommerce.campaign.domain.entity",
    "com.deepcommerce.campaign.domain.ownership",
    "com.deepcommerce.cart.domain.entity",
    "com.deepcommerce.cart.domain.ownership",
    "com.deepcommerce.catalog.domain.entity",
    "com.deepcommerce.customer.domain.entity",
    "com.deepcommerce.inventory.domain.entity",
    "com.deepcommerce.inventory.domain.ownership",
    "com.deepcommerce.order.domain.entity",
    "com.deepcommerce.order.domain.ownership",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.apps.commerce.ownership",
    "com.deepcommerce.campaign.domain.repository",
    "com.deepcommerce.campaign.domain.ownership",
    "com.deepcommerce.cart.domain.repository",
    "com.deepcommerce.cart.domain.ownership",
    "com.deepcommerce.catalog.domain.repository",
    "com.deepcommerce.customer.domain.repository",
    "com.deepcommerce.inventory.domain.repository",
    "com.deepcommerce.inventory.domain.ownership",
    "com.deepcommerce.order.domain.repository",
    "com.deepcommerce.order.domain.ownership",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class})
public class CommerceRuntimeApplication {
    private static final String CONFIG_NAME = "commerce-runtime";
    private static final String OWNER = "commerce";
    private static final String LABEL = "Commerce runtime";
    private enum Role {
        API("commerce-api", "servlet"),
        WORKER("commerce-worker", "none");

        private final String profile;
        private final String webType;

        Role(String profile, String webType) {
            this.profile = profile;
            this.webType = webType;
        }

        static Role resolve(List<String> profiles) {
            boolean api = profiles.contains(API.profile);
            boolean worker = profiles.contains(WORKER.profile);
            if (api == worker) {
                throw new IllegalStateException(LABEL + " requires exactly one role: "
                        + API.profile + " or " + WORKER.profile);
            }
            return api ? API : WORKER;
        }

        static Role from(Environment environment) {
            Role active = resolve(List.of(environment.getActiveProfiles()));
            // An explicit spring.profiles.active can shadow the role placeholder in commerce-runtime.yml.
            String[] requested = environment.getProperty("CE_COMMERCE_ROLE", String[].class);
            if (requested != null) {
                Role declared = resolve(List.of(requested));
                if (declared != active) {
                    throw new IllegalStateException(LABEL + " CE_COMMERCE_ROLE " + declared.profile
                            + " conflicts with active profile " + active.profile);
                }
            }
            return active;
        }
    }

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
            Role role = Role.from(environment);
            String expectedWebAppType = role.webType;
            String actual = environment.getProperty("spring.main.web-application-type");
            if (!expectedWebAppType.equals(actual)) {
                throw new IllegalStateException(LABEL + " profile " + role.profile
                        + " requires spring.main.web-application-type=" + expectedWebAppType);
            }
            ApplicationRuntimeSettings.validateSchema(environment, LABEL);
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
}
