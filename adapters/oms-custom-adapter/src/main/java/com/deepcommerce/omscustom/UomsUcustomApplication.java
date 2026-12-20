package com.deepcommerce.omscustom;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UomsUcustomApplication {
    public static void main(String[] args) {
        SpringApplication.run(UomsUcustomApplication.class, args);
    }
}
