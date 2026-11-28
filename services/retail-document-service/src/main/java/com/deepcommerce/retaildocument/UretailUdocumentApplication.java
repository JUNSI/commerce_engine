package com.deepcommerce.retaildocument;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class UretailUdocumentApplication {
    public static void main(String[] args) {
        SpringApplication.run(UretailUdocumentApplication.class, args);
    }
}
