package com.deepcommerce.logixforce;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UlogiUxforceApplication {
    public static void main(String[] args) {
        SpringApplication.run(UlogiUxforceApplication.class, args);
    }
}
