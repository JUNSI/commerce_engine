package com.deepcommerce.crmwebpower;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan(basePackages = {"com.deepcommerce.crmwebpoweradapter", "com.deepcommerce.adapterframework", "com.deepcommerce.platform"})
@EntityScan(basePackages = {"com.deepcommerce.crmwebpoweradapter", "com.deepcommerce.adapterframework", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.crmwebpoweradapter", "com.deepcommerce.adapterframework", "com.deepcommerce.platform"})
public class UcrmUwebpowerApplication {
    public static void main(String[] args) {
        SpringApplication.run(UcrmUwebpowerApplication.class, args);
    }
}
