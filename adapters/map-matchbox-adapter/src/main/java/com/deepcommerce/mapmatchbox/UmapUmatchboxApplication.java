package com.deepcommerce.mapmatchbox;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UmapUmatchboxApplication {
    public static void main(String[] args) {
        SpringApplication.run(UmapUmatchboxApplication.class, args);
    }
}
