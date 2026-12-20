package com.deepcommerce.addrtencent;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UaddrUtencentApplication {
    public static void main(String[] args) {
        SpringApplication.run(UaddrUtencentApplication.class, args);
    }
}
