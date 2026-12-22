package com.deepcommerce.adminbff.application.catalog;

import org.springframework.stereotype.Component;

/**
 * Static discovery used by local H2 / Docker Compose and as an explicit fallback.
 * Workload metadata comes from contracts/dependencies.yaml and health comes from
 * configured active Runtime actuator URLs; this never pretends to be Kubernetes.
 */
@Component
public class StaticServiceDiscoveryProvider implements ServiceDiscoveryProvider {

    @Override
    public String source() {
        return "static";
    }

    @Override
    public ServiceDiscoverySnapshot discover() {
        return ServiceDiscoverySnapshot.staticSnapshot();
    }
}
