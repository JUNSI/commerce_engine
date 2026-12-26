package com.deepcommerce.swse;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UswseApplication {
    public static void main(String[] args) {
        SpringApplication.run(UswseApplication.class, args);
    }
}
