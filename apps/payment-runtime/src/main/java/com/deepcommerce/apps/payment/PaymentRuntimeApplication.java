package com.deepcommerce.apps.payment;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.common.web.quota.TenantQuotaFilter;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.outbox.OutboxLeaseService;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.outbox.ScopeAwareOutboxCreationFactsProvider;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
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
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;

@SpringBootApplication(
    scanBasePackages = {
        "com.deepcommerce.apps.payment",
        "com.deepcommerce.payment.adapter",
        "com.deepcommerce.payment.application",
        "com.deepcommerce.payment.infrastructure"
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
    "com.deepcommerce.payment.domain.entity",
    "com.deepcommerce.platform.outbox",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.payment.domain.repository",
    "com.deepcommerce.platform.outbox",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.idempotency"
})
@EnableJpaAuditing
@EnableScheduling
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class,
        SiemAuditForwarder.class, OwnershipEnforcementFilter.class, TenantQuotaFilter.class, OutboxWriter.class, OutboxLeaseService.class,
        OutboxRelayPoller.class})
public class PaymentRuntimeApplication {
    private static final String CONFIG_NAME = "payment-runtime";
    private static final String OWNER = "payment";
    private static final String LABEL = "Payment runtime";
    private static final String API_PROFILE = "payment-api";
    private static final String WORKER_PROFILE = "payment-worker";

    public static void main(String[] args) {
        var application = application();
        application.setKeepAlive(true);
        application.run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(PaymentRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardPaymentRuntimeSettings(Environment environment) {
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
    OutboxCreationFactsProvider paymentOutboxCreationFactsProvider(
            @Value("${spring.application.name:payment-runtime}") String sourceService) {
        return new ScopeAwareOutboxCreationFactsProvider(sourceService);
    }

    @Bean
    FlywayMigrationInitializer paymentMigration(DataSource dataSource) {
        Flyway composed = new ApplicationMigrationComposer().prepare(OWNER, dataSource);
        ClassLoader loader = new RuntimeMigrationClassLoader(composed.getConfiguration().getClassLoader());
        Flyway migration = new FluentConfiguration(loader)
            .configuration(composed.getConfiguration())
            .load();
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    @ConditionalOnProperty(name = "ce.payment.rabbit.topology.enabled", havingValue = "true")
    RabbitAdmin paymentTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }

    /**
     * Excludes legacy payment-service {@code db/migration} scripts from the runtime Flyway scan.
     * Payment Runtime owns migrations under {@code db/ce-application/payment} composed with the
     * platform {@code db/migration}; the legacy service scripts reuse platform version numbers.
     */
    private static final class RuntimeMigrationClassLoader extends ClassLoader {
        private RuntimeMigrationClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            Enumeration<URL> resources = super.getResources(name);
            if (name == null || !name.startsWith("db/migration")) {
                return resources;
            }
            List<URL> filtered = new ArrayList<>();
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                if (!url.toExternalForm().contains("payment-service")) {
                    filtered.add(url);
                }
            }
            return Collections.enumeration(filtered);
        }

        @Override
        public URL getResource(String name) {
            URL url = super.getResource(name);
            if (url != null && name != null && name.startsWith("db/migration")
                    && url.toExternalForm().contains("payment-service")) {
                return null;
            }
            return url;
        }
    }
}
