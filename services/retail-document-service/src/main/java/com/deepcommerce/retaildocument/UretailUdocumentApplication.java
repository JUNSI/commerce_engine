package com.deepcommerce.retaildocument;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {"com.deepcommerce.retaildocument", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.retaildocument", "com.deepcommerce.platform"})
public class UretailUdocumentApplication {
    public static void main(String[] args) {
        SpringApplication.run(UretailUdocumentApplication.class, args);
    }
}
