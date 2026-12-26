package com.deepcommerce.logisf;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UlogiUsfApplication {
    public static void main(String[] args) {
        SpringApplication.run(UlogiUsfApplication.class, args);
    }
}
