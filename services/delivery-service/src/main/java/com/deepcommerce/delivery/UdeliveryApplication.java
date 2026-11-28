package com.deepcommerce.delivery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UdeliveryApplication {
    public static void main(String[] args) {
        SpringApplication.run(UdeliveryApplication.class, args);
    }
}
