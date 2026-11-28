package com.deepcommerce.omsbaozunadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.omsbaozunadapter.adapter.BaozunOmsAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final BaozunOmsAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerOms(adapter);
    }
}
