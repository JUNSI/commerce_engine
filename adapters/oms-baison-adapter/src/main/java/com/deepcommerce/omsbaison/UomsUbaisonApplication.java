package com.deepcommerce.omsbaison;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UomsUbaisonApplication {
    public static void main(String[] args) {
        SpringApplication.run(UomsUbaisonApplication.class, args);
    }
}
