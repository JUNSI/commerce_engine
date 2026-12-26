package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.domain.adapter.AdapterConfigHistoryRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import com.deepcommerce.adminbff.application.DataSeeder;
import com.deepcommerce.adminbff.application.CrmMockWiringRunner;

import jakarta.persistence.EntityManagerFactory;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "grpc.server.address=127.0.0.1"
})
class AdminBffApplicationTests extends AbstractIntegrationTest {
    // net.devh 2.15 uses the removed Spring SocketUtils when configured with port zero.
    @org.springframework.test.context.DynamicPropertySource
    static void grpcPort(org.springframework.test.context.DynamicPropertyRegistry registry) {
        int port = org.springframework.test.util.TestSocketUtils.findAvailableTcpPort();
        registry.add("grpc.server.port", () -> port);
    }

    private static HikariDataSource testPool;

    @AfterAll
    static void poolClosedBeforeContainerTeardown() {
        // JUnit runs this before the Testcontainers afterAll callback.
        assertThat(testPool).isNotNull();
        assertThat(testPool.isClosed()).isTrue();
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void contextLoads(@Autowired HikariDataSource pool, @Autowired Flyway flyway, @Autowired EntityManagerFactory factory,
                      @Autowired AdapterConfigHistoryRepository history, @Autowired ApplicationContext context) {
        testPool = pool;
        assertThat(pool.isClosed()).isFalse();
        assertThat(context.getBeansOfType(DataSeeder.class)).isEmpty();
        assertThat(context.getBeansOfType(CrmMockWiringRunner.class)).isEmpty();
        flyway.validate();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
        factory.unwrap(SessionFactory.class).getSchemaManager().validateMappedObjects();
        assertThat(history.count()).isZero();
    }
}
