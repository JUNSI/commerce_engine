package com.deepcommerce.scheduler;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing

@EntityScan(basePackages = {"com.deepcommerce.scheduler", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.scheduler", "com.deepcommerce.platform"})
public class UschedulerApplication {
    public static void main(String[] args) {
        SpringApplication.run(UschedulerApplication.class, args);
    }
}
