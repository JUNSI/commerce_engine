package com.deepcommerce.campaign;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EnableJpaAuditing
@EntityScan(basePackages = {"com.deepcommerce.campaign", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.campaign", "com.deepcommerce.platform"})
public class UcampaignApplication {
    public static void main(String[] args) {
        SpringApplication.run(UcampaignApplication.class, args);
    }
}
