package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Registers all OMS adapter beans discovered by the integration runtime component scan.
 */
@Component
@RequiredArgsConstructor
public class IntegrationAdapterRegistrar {

    private final AdapterRegistry registry;
    private final List<OmsAdapter> omsAdapters;

    @PostConstruct
    void registerAdapters() {
        for (OmsAdapter adapter : omsAdapters) {
            registry.registerOms(adapter);
        }
    }
}
