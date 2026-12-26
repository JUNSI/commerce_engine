package com.deepcommerce.paycod;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UpayUcodApplication {
    public static void main(String[] args) {
        SpringApplication.run(UpayUcodApplication.class, args);
    }
}
