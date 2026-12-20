package com.deepcommerce.rwf;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UrwfApplication {
    public static void main(String[] args) {
        SpringApplication.run(UrwfApplication.class, args);
    }
}
