package com.deepcommerce.omssapadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.omssapadapter.adapter.SapOmsAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final SapOmsAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerOms(adapter);
    }
}
