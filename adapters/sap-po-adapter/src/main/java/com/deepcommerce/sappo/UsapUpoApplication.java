package com.deepcommerce.sappo;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UsapUpoApplication {
    public static void main(String[] args) {
        SpringApplication.run(UsapUpoApplication.class, args);
    }
}
