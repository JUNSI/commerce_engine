package com.deepcommerce.apps.commerce.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.replay.enabled", havingValue = "true")
class OrderSearchReplayConfiguration {
    @Bean
    OrderSearchProjectionOrigin replayOrigin(EntityManager em, JdbcTemplate jdbc, ObjectMapper mapper) {
        return new OrderSearchProjectionOrigin(em, jdbc, mapper);
    }
}
