package com.deepcommerce.logisfadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.logisfadapter.adapter.SfLogiAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final SfLogiAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerLogi(adapter);
    }
}
