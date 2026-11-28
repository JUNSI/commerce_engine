package com.deepcommerce.logixforceadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.logixforceadapter.adapter.XforceLogiAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final XforceLogiAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerLogi(adapter);
    }
}
