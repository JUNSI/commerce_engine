package com.deepcommerce.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UnotificationApplication {
    public static void main(String[] args) {
        SpringApplication.run(UnotificationApplication.class, args);
    }
}
