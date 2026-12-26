package com.deepcommerce.payalipay;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UpayUalipayApplication {
    public static void main(String[] args) {
        SpringApplication.run(UpayUalipayApplication.class, args);
    }
}
