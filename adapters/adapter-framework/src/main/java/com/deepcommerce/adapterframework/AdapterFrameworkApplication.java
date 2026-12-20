package com.deepcommerce.adapterframework;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@EnableAdapterPersistence
@SpringBootApplication
public class AdapterFrameworkApplication {
    public static void main(String[] args) {
        SpringApplication.run(AdapterFrameworkApplication.class, args);
    }
}
