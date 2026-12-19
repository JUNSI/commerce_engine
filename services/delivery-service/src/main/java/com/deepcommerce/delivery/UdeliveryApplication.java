package com.deepcommerce.delivery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {"com.deepcommerce.delivery", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.delivery", "com.deepcommerce.platform"})
public class UdeliveryApplication {
    public static void main(String[] args) {
        SpringApplication.run(UdeliveryApplication.class, args);
    }
}
