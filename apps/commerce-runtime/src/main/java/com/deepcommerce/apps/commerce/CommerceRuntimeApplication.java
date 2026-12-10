package com.deepcommerce.apps.commerce;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/**
 * Commerce Runtime Application.
 *
 * Aggregates core commerce domain services (order, cart, catalog, customer, inventory, campaign)
 * into a single deployable unit.
 *
 * Profiles:
 * - commerce-api: exposes REST/gRPC endpoints (web-application-type: servlet)
 * - commerce-worker: consumes background jobs (web-application-type: none)
 */
@SpringBootApplication
@ComponentScan(basePackages = {
        "com.deepcommerce.apps.commerce",
        "com.deepcommerce.order",
        "com.deepcommerce.cart",
        "com.deepcommerce.catalog",
        "com.deepcommerce.customer",
        "com.deepcommerce.inventory",
        "com.deepcommerce.campaign",
        "com.deepcommerce.common",
        "com.deepcommerce.platform"
})
public class CommerceRuntimeApplication {
    public static void main(String[] args) {
        SpringApplication.run(CommerceRuntimeApplication.class, args);
    }
}
