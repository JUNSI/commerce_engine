package com.deepcommerce.apps.management;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.permission.Role;
import com.deepcommerce.adminbff.domain.permission.RoleRepository;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnership;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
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
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoReactiveDataAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoReactiveRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoReactiveAutoConfiguration;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import javax.sql.DataSource;
import java.util.Map;

@SpringBootApplication(exclude = {FlywayAutoConfiguration.class, CommonPersistenceAutoConfiguration.class,
        CommonEventAutoConfiguration.class, CommonWebAutoConfiguration.class,
        MongoAutoConfiguration.class, MongoDataAutoConfiguration.class, MongoRepositoriesAutoConfiguration.class,
        MongoReactiveAutoConfiguration.class, MongoReactiveDataAutoConfiguration.class,
        MongoReactiveRepositoriesAutoConfiguration.class, RedisAutoConfiguration.class,
        RedisReactiveAutoConfiguration.class, RedisRepositoriesAutoConfiguration.class})
@EntityScan(basePackageClasses = {
        ConfigEntry.class,
        ConfigEntryOwnership.class,
        AuditLog.class,
        Role.class,
        ConsumedEvent.class,
        DeadLetterEvent.class,
        IdempotencyRecord.class,
        OutboxEvent.class
})
@EnableJpaRepositories(basePackageClasses = {
        ConfigEntryRepository.class,
        ConfigEntryOwnershipRepository.class,
        AuditLogRepository.class,
        RoleRepository.class,
        ConsumedEventRepository.class,
        DeadLetterRepository.class,
        IdempotencyRecordRepository.class,
        OutboxEventRepository.class
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        VerifiedAdminIdentityClient.class,
        com.deepcommerce.platform.consumer.InboxProcessor.class,
        com.deepcommerce.platform.outbox.OutboxWriter.class,
        com.deepcommerce.platform.config.OutboxRelayConfiguration.class})
public class ManagementRuntimeApplication {
    private static final String CONFIG_NAME = "management-runtime";
    private static final String OWNER = "management";

    public static void main(String[] args) {
        application().run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(ManagementRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardManagementRuntimeSettings(Environment environment) {
        return factory -> ApplicationRuntimeSettings.validate(environment, "Management runtime", CONFIG_NAME, OWNER);
    }

    @Bean
    FlywayMigrationInitializer managementMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare(OWNER, dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    RabbitAdmin managementTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
