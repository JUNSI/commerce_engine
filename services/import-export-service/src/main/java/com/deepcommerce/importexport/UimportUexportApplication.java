package com.deepcommerce.importexport;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UimportUexportApplication {
    public static void main(String[] args) {
        SpringApplication.run(UimportUexportApplication.class, args);
    }
}
