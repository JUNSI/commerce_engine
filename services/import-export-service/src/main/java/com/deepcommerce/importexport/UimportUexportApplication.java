package com.deepcommerce.importexport;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {"com.deepcommerce.importexport", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.importexport", "com.deepcommerce.platform"})
public class UimportUexportApplication {
    public static void main(String[] args) {
        SpringApplication.run(UimportUexportApplication.class, args);
    }
}
