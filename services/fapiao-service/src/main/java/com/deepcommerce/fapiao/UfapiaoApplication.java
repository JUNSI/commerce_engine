package com.deepcommerce.fapiao;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {
    "com.deepcommerce.fapiao.domain.entity",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.fapiao.domain.repository",
    "com.deepcommerce.platform.outbox"
})
public class UfapiaoApplication {
    public static void main(String[] args) {
        SpringApplication.run(UfapiaoApplication.class, args);
    }
}
