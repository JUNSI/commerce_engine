package com.deepcommerce.apps.commerce.projection;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Worker configuration for order search projection processing.
 */
@Configuration
@Profile("commerce-worker")
public class OrderSearchWorkerConfiguration {

    @Bean
    public OrderSearchReplayCommand orderSearchReplayCommand(OrderSearchProjectionReader reader) {
        return new OrderSearchReplayCommand(reader);
    }
}
