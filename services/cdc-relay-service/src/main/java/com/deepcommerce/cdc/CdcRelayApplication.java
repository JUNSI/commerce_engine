package com.deepcommerce.cdc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EntityScan(basePackages = {"com.deepcommerce.cdc", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.cdc", "com.deepcommerce.platform"})
public class CdcRelayApplication {
    public static void main(String[] args) {
        SpringApplication.run(CdcRelayApplication.class, args);
    }
}
