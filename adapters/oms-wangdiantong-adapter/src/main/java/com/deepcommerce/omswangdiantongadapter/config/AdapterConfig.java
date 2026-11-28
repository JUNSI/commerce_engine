package com.deepcommerce.omswangdiantongadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.omswangdiantongadapter.adapter.WangdiantongOmsAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final WangdiantongOmsAdapter adapter;

    @PostConstruct
    public void init() {
        registry.registerOms(adapter);
    }
}
