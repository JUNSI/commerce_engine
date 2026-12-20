package com.deepcommerce.fapiaoxforce;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UfapiaoUxforceApplication {
    public static void main(String[] args) {
        SpringApplication.run(UfapiaoUxforceApplication.class, args);
    }
}
