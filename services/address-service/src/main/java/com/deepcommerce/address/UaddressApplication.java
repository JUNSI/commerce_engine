package com.deepcommerce.address;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UaddressApplication {
    public static void main(String[] args) {
        SpringApplication.run(UaddressApplication.class, args);
    }
}
