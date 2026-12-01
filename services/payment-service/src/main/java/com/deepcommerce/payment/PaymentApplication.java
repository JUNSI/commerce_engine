package com.deepcommerce.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EnableScheduling

@EntityScan(basePackages = {"com.deepcommerce.payment.domain.entity", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.payment.domain.repository", "com.deepcommerce.platform"})
public class PaymentApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentApplication.class, args);
    }
}
