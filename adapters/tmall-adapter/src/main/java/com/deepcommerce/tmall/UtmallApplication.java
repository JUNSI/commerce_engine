package com.deepcommerce.tmall;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UtmallApplication {
    public static void main(String[] args) {
        SpringApplication.run(UtmallApplication.class, args);
    }
}
