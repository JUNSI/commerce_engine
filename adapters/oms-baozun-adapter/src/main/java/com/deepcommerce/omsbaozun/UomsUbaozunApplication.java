package com.deepcommerce.omsbaozun;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UomsUbaozunApplication {
    public static void main(String[] args) {
        SpringApplication.run(UomsUbaozunApplication.class, args);
    }
}
