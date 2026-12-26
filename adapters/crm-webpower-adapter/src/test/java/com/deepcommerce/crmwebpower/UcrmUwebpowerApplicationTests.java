package com.deepcommerce.crmwebpower;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class UcrmUwebpowerApplicationTests extends AbstractIntegrationTest {
    @Test
    void contextLoads(@Autowired Flyway flyway, @Autowired OutboxEventRepository events,
                      @Autowired AdapterRegistry registry) {
        assertThat(registry.getCrm("webpower")).isNotNull();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(events.count()).isZero();
    }
}
