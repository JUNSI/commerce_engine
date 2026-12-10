package com.deepcommerce.crmwebpoweradapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.crmwebpoweradapter.adapter.WebpowerCrmAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final WebpowerCrmAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerCrm(adapter);
    }
}
