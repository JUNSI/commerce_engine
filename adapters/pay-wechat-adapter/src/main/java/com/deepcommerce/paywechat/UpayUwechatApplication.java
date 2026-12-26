package com.deepcommerce.paywechat;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableAdapterPersistence
public class UpayUwechatApplication {
    public static void main(String[] args) {
        SpringApplication.run(UpayUwechatApplication.class, args);
    }
}
