package com.deepcommerce.omsbaisonadapter.config;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;
import java.util.List;

@Configuration
@RequiredArgsConstructor
public class AdapterConfig {
    private final AdapterRegistry registry;
    private final List<OmsAdapter> omsAdapters;

    @PostConstruct
    public void registerAdapters() {
        for (OmsAdapter adapter : omsAdapters) {
            registry.registerOms(adapter);
        }
    }
}
