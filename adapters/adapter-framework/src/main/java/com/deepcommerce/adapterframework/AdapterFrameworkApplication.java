package com.deepcommerce.adapterframework;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
@EntityScan(basePackages = {
    "com.deepcommerce.adapterframework",
    "com.deepcommerce.platform.outbox",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.adapterframework",
    "com.deepcommerce.platform.outbox",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency"
})
public class AdapterFrameworkApplication {
    public static void main(String[] args) {
        SpringApplication.run(AdapterFrameworkApplication.class, args);
    }
}
