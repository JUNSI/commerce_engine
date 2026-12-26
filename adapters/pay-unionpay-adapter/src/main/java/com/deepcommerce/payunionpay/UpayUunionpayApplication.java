package com.deepcommerce.payunionpay;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UpayUunionpayApplication {
    public static void main(String[] args) {
        SpringApplication.run(UpayUunionpayApplication.class, args);
    }
}
