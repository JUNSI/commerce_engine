package com.deepcommerce.cart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing

@EntityScan(basePackages = {"com.deepcommerce.cart.domain.entity", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.cart.domain.repository", "com.deepcommerce.platform"})
public class CartApplication {
    public static void main(String[] args) {
        SpringApplication.run(CartApplication.class, args);
    }
}
