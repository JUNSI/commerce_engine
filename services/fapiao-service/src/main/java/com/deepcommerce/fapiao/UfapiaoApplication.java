package com.deepcommerce.fapiao;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UfapiaoApplication {
    public static void main(String[] args) {
        SpringApplication.run(UfapiaoApplication.class, args);
    }
}
