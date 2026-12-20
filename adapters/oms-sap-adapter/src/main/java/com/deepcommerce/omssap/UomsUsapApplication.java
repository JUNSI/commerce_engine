package com.deepcommerce.omssap;

import com.deepcommerce.adapterframework.EnableAdapterPersistence;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

@SpringBootApplication
@EnableAdapterPersistence
@org.springframework.scheduling.annotation.EnableScheduling
@ComponentScan(basePackages = {"com.deepcommerce.omssapadapter", "com.deepcommerce.adapterframework", "com.deepcommerce.platform"},
        excludeFilters = {
            @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
            @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                classes = com.deepcommerce.adapterframework.AdapterFrameworkApplication.class)
        })
public class UomsUsapApplication {
    public static void main(String[] args) {
        SpringApplication.run(UomsUsapApplication.class, args);
    }
}
