package com.deepcommerce.crmwebpower;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@SpringBootApplication
@EnableAdapterPersistence
@org.springframework.scheduling.annotation.EnableScheduling
@ComponentScan(basePackages = {"com.deepcommerce.crmwebpoweradapter", "com.deepcommerce.adapterframework", "com.deepcommerce.platform"},
        excludeFilters = @ComponentScan.Filter(type = org.springframework.context.annotation.FilterType.ASSIGNABLE_TYPE,
                classes = com.deepcommerce.adapterframework.AdapterFrameworkApplication.class))
public class UcrmUwebpowerApplication {
    public static void main(String[] args) {
        SpringApplication.run(UcrmUwebpowerApplication.class, args);
    }
}
