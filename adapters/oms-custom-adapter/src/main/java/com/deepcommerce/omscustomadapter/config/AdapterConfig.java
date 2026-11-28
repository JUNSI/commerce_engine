package com.deepcommerce.omscustomadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.omscustomadapter.adapter.CustomOmsAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final CustomOmsAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerOms(adapter);
    }
}
