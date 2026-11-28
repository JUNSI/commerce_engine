package com.deepcommerce.configuration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UconfigurationApplication {
    public static void main(String[] args) {
        SpringApplication.run(UconfigurationApplication.class, args);
    }
}
