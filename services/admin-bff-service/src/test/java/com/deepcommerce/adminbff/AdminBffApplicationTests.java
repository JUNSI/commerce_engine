package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.domain.adapter.AdapterConfigHistoryRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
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

    @Test
    void contextLoads(@Autowired Flyway flyway, @Autowired EntityManagerFactory factory,
                      @Autowired AdapterConfigHistoryRepository history, @Autowired ApplicationContext context) {
        assertThat(context.getBeansOfType(DataSeeder.class)).isEmpty();
        assertThat(context.getBeansOfType(CrmMockWiringRunner.class)).isEmpty();
        flyway.validate();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
        factory.unwrap(SessionFactory.class).getSchemaManager().validateMappedObjects();
        assertThat(history.count()).isZero();
    }
}
