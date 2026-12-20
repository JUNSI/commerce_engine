package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.domain.adapter.AdapterConfigHistoryRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import jakarta.persistence.EntityManagerFactory;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "grpc.server.port=0"
})
class AdminBffApplicationTests extends AbstractIntegrationTest {
    @Test
    void contextLoads(@Autowired Flyway flyway, @Autowired EntityManagerFactory factory,
                      @Autowired AdapterConfigHistoryRepository history) {
        flyway.validate();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
        factory.unwrap(SessionFactory.class).getSchemaManager().validateMappedObjects();
        assertThat(history.count()).isZero();
    }
}
