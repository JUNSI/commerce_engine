package com.deepcommerce.adapterframework;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = "spring.application.name=adapter-framework-test")
class AdapterFrameworkApplicationTests extends AbstractIntegrationTest {
    @Autowired private AdapterRegistry registry;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void contextLoads() {
        assertThat(registry).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM message_audits", Integer.class)).isZero();
    }
}
