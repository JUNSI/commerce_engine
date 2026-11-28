package com.deepcommerce.common.persistence.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration
@ComponentScan(basePackages = {
        "com.deepcommerce.common.persistence",
        "com.deepcommerce.platform.idempotency",
        "com.deepcommerce.platform.entity",
        "com.deepcommerce.platform.document"
})
public class CommonPersistenceAutoConfiguration {
}
