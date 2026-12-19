package com.deepcommerce.configuration;

import com.deepcommerce.configuration.application.service.ConfigItemService;
import com.deepcommerce.configuration.domain.entity.ConfigItem;
import com.deepcommerce.configuration.domain.repository.ConfigItemRepository;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConfigItemServiceTest {

    @Mock ConfigItemRepository repository;
    ConfigItemService service;
    List<ConfigItem> items = new ArrayList<>();
    AtomicLong ids = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        lenient().when(repository.findAll()).thenAnswer(inv -> new ArrayList<>(items));
        lenient().when(repository.save(any(ConfigItem.class))).thenAnswer(inv -> {
            ConfigItem item = inv.getArgument(0);
            if (item.getId() == null) {
                item.setId(ids.getAndIncrement());
                items.add(item);
            } else {
                items.removeIf(existing -> existing == item || (existing.getId() != null && existing.getId().equals(item.getId())));
                items.add(item);
            }
            return item;
        });
        service = new ConfigItemService(repository);
        service.seedDefaultConfig();
    }

    private ConfigItem candidate(String scope, String tenant, String maison, String channel,
                                 String key, String value) {
        ConfigItem item = new ConfigItem();
        item.setScopeLevel(scope);
        item.setTenantId(tenant);
        item.setMaisonId(maison);
        item.setChannelType(channel);
        item.setConfigKey(key);
        item.setConfigValue(value);
        return item;
    }

    @Test
    void maisonCanChangePermittedDefaultButCannotRelaxGroupHardConstraints() {
        ConfigItem narrowed = service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "payment.allowed_methods", "ALIPAY"));
        assertThat(narrowed.getConfigValue()).isEqualTo("ALIPAY");

        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "payment.allowed_methods", "ALIPAY,COD")))
            .isInstanceOf(DcException.class);
        service.save(candidate("GROUP", "group", null, null, "payment.allowed_methods", "ALIPAY"));
        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "payment.allowed_methods", "WECHAT_PAY")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("hard constraint");

        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "security.require_mfa", "false")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("cannot be overridden");

        ConfigItem gold = service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "discount.gold", "0.12"));
        assertThat(gold.getConfigValue()).isEqualTo("0.12");
        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "discount.gold", "0.25")))
            .isInstanceOf(DcException.class);
    }

    @Test
    void externalMasterDataIsReadOnlyAndUnknownKeysAreRejected() {
        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "master.store.registry", "tampered")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("read-only");
        assertThatThrownBy(() -> service.save(candidate("MAISON", "maison-a", "maison-a", null,
            "unregistered.key", "x")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Unknown configuration key");
    }

    @Test
    void detailedResolutionDistinguishesSetInheritedLockedMissingDisabledAndExternal() {
        service.save(candidate("MAISON", "maison-a", "maison-a", null, "discount.gold", "0.11"));
        List<Map<String, Object>> maisonDetailed = service.effectiveDetailed("maison-a", "maison-a", null, null, null);
        Map<String, Map<String, Object>> maisonByKey = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : maisonDetailed) maisonByKey.put(String.valueOf(row.get("key")), row);
        assertThat(maisonByKey.get("discount.gold").get("status")).isEqualTo("SET");
        assertThat(maisonByKey.get("discount.gold").get("value")).isEqualTo("0.11");
        assertThat(maisonByKey.get("security.require_mfa").get("status")).isEqualTo("LOCKED");
        assertThat(maisonByKey.get("master.store.registry").get("status")).isEqualTo("EXTERNAL_READONLY");
        assertThat(maisonByKey.get("master.store.registry").get("externalReadOnly")).isEqualTo(true);

        List<Map<String, Object>> detailed = service.effectiveDetailed("maison-a", "maison-a", "web", null, null);
        Map<String, Map<String, Object>> byKey = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : detailed) byKey.put(String.valueOf(row.get("key")), row);
        assertThat(byKey.get("discount.gold").get("status")).isEqualTo("INHERITED");
        assertThat(byKey.get("payment.enabled").get("status")).isEqualTo("SET");
        assertThat(byKey.get("discount.enabled").get("status")).isEqualTo("MISSING");

        // Channel retail has disabled payment.enabled seeded as false.
        List<Map<String, Object>> retail = service.effectiveDetailed("maison-a", "maison-a", "retail", null, null);
        Map<String, Map<String, Object>> retailByKey = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : retail) retailByKey.put(String.valueOf(row.get("key")), row);
        assertThat(retailByKey.get("payment.enabled").get("status")).isEqualTo("DISABLED");

        // Deterministic same-input resolution.
        assertThat(service.effective("maison-a", "maison-a", "web", null, null))
            .isEqualTo(service.effective("maison-a", "maison-a", "web", null, null));
    }
}
