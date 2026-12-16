package com.deepcommerce.apps.commerce.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api & !commerce-worker")
@ConditionalOnExpression("${ce.order-search.replay.enabled:false} || ${ce.order-search.read.enabled:false}")
class OrderSearchReplayConfiguration {
    @Bean
    OrderSearchProjectionOrigin replayOrigin(EntityManager em, JdbcTemplate jdbc, ObjectMapper mapper) {
        return new OrderSearchProjectionOrigin(em, jdbc, mapper);
    }
}
