package com.deepcommerce.apps.commerce;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationOwnershipArchitectureTest {
    @Test
    void commerceRuntime_shouldOnlyDependOnCommerceDomains() {
        var loader = CommerceRuntimeApplication.class.getClassLoader();
        for (String path : List.of("payment/domain/repository/PaymentRepository",
                "configuration/domain/repository/ConfigEntryRepository",
                "adminbff/domain/adapter/CallLog",
                "adapterframework/audit/domain/entity/MessageAudit")) {
            assertThat(loader.getResource("com/deepcommerce/" + path + ".class")).as(path).isNull();
        }
    }
}
