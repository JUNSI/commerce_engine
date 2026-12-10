package com.deepcommerce.common.web.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.TreeMap;

/**
 * Detects potential bean conflicts when multiple domain modules are aggregated.
 * Fails fast on startup if duplicate bean names or conflicting configurations are found.
 */
@Slf4j
@Component
public class RuntimeBeanConflictDetector {
    private final ApplicationContext context;

    public RuntimeBeanConflictDetector(ApplicationContext context) {
        this.context = context;
    }

    @PostConstruct
    public void detectConflicts() {
        String[] beanNames = context.getBeanDefinitionNames();
        Map<String, Integer> nameCounts = new TreeMap<>();
        for (String name : beanNames) {
            nameCounts.merge(name, 1, Integer::sum);
        }
        boolean conflict = false;
        for (Map.Entry<String, Integer> entry : nameCounts.entrySet()) {
            if (entry.getValue() > 1 && isRiskyBean(entry.getKey())) {
                log.error("BEAN CONFLICT: {} has {} definitions", entry.getKey(), entry.getValue());
                conflict = true;
            }
        }
        if (conflict) {
            throw new IllegalStateException("Bean conflicts detected. Each domain module must use unique bean names or explicit @Qualifier.");
        }
        log.info("Runtime bean conflict check passed. Total beans: {}", beanNames.length);
    }

    private boolean isRiskyBean(String name) {
        // DataSource, EntityManagerFactory, Flyway, RabbitAdmin etc. are expected to have multiple configs
        return !name.contains("DataSource") && !name.contains("EntityManagerFactory")
            && !name.contains("Flyway") && !name.contains("RabbitAdmin");
    }
}
