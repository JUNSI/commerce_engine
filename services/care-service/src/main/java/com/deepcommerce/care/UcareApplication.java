package com.deepcommerce.care;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UcareApplication {
    public static void main(String[] args) {
        SpringApplication.run(UcareApplication.class, args);
    }
}
