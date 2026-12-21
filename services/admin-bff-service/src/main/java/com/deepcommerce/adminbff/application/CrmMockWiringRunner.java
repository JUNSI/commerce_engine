package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.Adapter;
import com.deepcommerce.adminbff.domain.adapter.AdapterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * At startup, ensures the crm-webpower adapter points to the mock CRM endpoint
 * so that CRM proxy operations produce real (mock) HTTP calls.
 */
@Slf4j
@Component
@Profile("local & !prod & !production")
@ConditionalOnProperty(name = "ce.admin.local-demo.enabled", havingValue = "true")
@RequiredArgsConstructor
public class CrmMockWiringRunner implements CommandLineRunner {

    private final AdapterRepository adapterRepository;

    private static final String CRM_VENDOR = "crm-webpower";
    private static final String MOCK_ENDPOINT = "http://mock-crm:8082";

    @Override
    @Transactional
    public void run(String... args) {
        adapterRepository.findByVendor(CRM_VENDOR).ifPresent(adapter -> {
            String current = adapter.getEndpointUrl();
            if (current == null || !current.contains("mock-crm")) {
                adapter.setEndpointUrl(MOCK_ENDPOINT);
                adapter.setBaseUrl(MOCK_ENDPOINT);
                adapterRepository.save(adapter);
                log.info("Wired {} adapter endpoint to mock CRM: {}", CRM_VENDOR, MOCK_ENDPOINT);
            } else {
                log.debug("{} adapter already wired to mock CRM", CRM_VENDOR);
            }
        });
    }
}
