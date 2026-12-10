package com.deepcommerce.configuration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {"com.deepcommerce.configuration", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.configuration", "com.deepcommerce.platform"})
public class UconfigurationApplication {
    public static void main(String[] args) {
        SpringApplication.run(UconfigurationApplication.class, args);
    }
}
