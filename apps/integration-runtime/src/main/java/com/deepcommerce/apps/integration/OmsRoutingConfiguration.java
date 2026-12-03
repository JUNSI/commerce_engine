package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.OmsConnectorBinding;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.List;

/** Exposes only explicitly installed provider bindings to trusted internal callers. */
@Configuration(proxyBeanMethods = false)
class OmsRoutingConfiguration {
    @Bean
    AdapterRegistry adapterRegistry(Environment environment, List<OmsConnectorBinding> bindings) {
        var registry = new AdapterRegistry(environment);
        bindings.forEach(registry::registerTypedOms);
        return registry;
    }
}
