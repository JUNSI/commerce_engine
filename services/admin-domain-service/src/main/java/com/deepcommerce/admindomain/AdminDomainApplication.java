package com.deepcommerce.admindomain;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.boot.autoconfigure.domain.EntityScan;

@SpringBootApplication
@EntityScan(basePackages = {"com.deepcommerce.admindomain", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.admindomain", "com.deepcommerce.platform"})
public class AdminDomainApplication {
    public static void main(String[] args) {
        SpringApplication.run(AdminDomainApplication.class, args);
    }
}
