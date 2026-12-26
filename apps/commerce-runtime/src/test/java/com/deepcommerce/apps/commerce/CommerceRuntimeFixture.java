package com.deepcommerce.apps.commerce;

import com.deepcommerce.platform.RuntimeInfrastructure;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class CommerceRuntimeFixture extends RuntimeInfrastructure {
    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        configure(properties, "CE_COMMERCE");
        properties.add("spring.rabbitmq.host", broker::getHost);
        properties.add("spring.rabbitmq.port", broker::getAmqpPort);
        properties.add("spring.rabbitmq.username", broker::getAdminUsername);
        properties.add("spring.rabbitmq.password", broker::getAdminPassword);
    }

    @Autowired
    ApplicationContext context;

    void verifyBoundaries() {
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1"
                + " ORDER BY installed_rank", String.class)).containsExactly("1", "22", "23", "27", "37", "38", "39",
                        "40", "41", "42", "43", "44");
        jdbc.queryForList("SELECT order_id, request_body FROM checkout_invoice_request LIMIT 0");
        jdbc.queryForList("SELECT checkout_line_id, master_line_id FROM checkout_cart_lineage LIMIT 0");
        jdbc.queryForList("SELECT quote_id, principal_key FROM checkout_quote_snapshot LIMIT 0");
        jdbc.queryForList("SELECT order_id, quote_id FROM order_checkout_quote LIMIT 0");
        jdbc.queryForList("SELECT request_key, result_ref FROM scoped_command_receipt LIMIT 0");
        for (String name : List.of("orderRepository", "cartRepository", "productRepository",
                "customerRepository", "stockRepository", "campaignRepository")) {
            assertThat(context.containsBean(name)).as(name).isTrue();
        }
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlq.domain.events")).isNotNull();
    }
}
