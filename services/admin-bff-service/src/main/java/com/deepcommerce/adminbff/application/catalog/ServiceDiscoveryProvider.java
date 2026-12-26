package com.deepcommerce.adminbff.application.catalog;

/** Read-only source for deployed workload discovery. */
public interface ServiceDiscoveryProvider {
    String source();

    ServiceDiscoverySnapshot discover();
}
