package com.deepcommerce.apps.commerce.projection;

import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.read.enabled", havingValue = "true")
class OrderSearchReadConfiguration {
    @Bean(destroyMethod = "close")
    RestClientTransport orderSearchReadTransport(@Value("${ce.order-search.endpoint}") String endpoint,
            ObjectMapper mapper, @Value("${ce.order-search.timeout-ms:2000}") int timeout) {
        return OrderSearchWorkerConfiguration.transport(endpoint, mapper, timeout);
    }
}
