package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.config.*;
import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.permission.*;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class InitCheckController {

    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;
    private final ReferentialRepository referentialRepository;
    private final ConfigEntryRepository configEntryRepository;
    private final FeatureFlagRepository featureFlagRepository;
    private final ComplianceRuleRepository complianceRuleRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;

    @RequirePermission("dc:dashboard:view")
    @GetMapping("/init-status")
    public Result<InitStatusResp> getInitStatus() {
        List<CheckItem> items = new ArrayList<>();
        items.add(new CheckItem("stores", "Store / Warehouse", "OC → Store Mgmt", storeRepository.count() > 0, "/oc/stores"));
        items.add(new CheckItem("products", "Product Catalog", "OC → Product Mgmt", productRepository.count() > 0, "/oc/products"));
        items.add(new CheckItem("referentials", "Referential Data", "SC → Referential Mgmt", referentialRepository.count() > 0, "/sc/referentials"));
        items.add(new CheckItem("configEntries", "System Config", "SC → Config Center", configEntryRepository.count() > 0, "/sc/configs"));
        items.add(new CheckItem("featureFlags", "Feature Flags", "SC → Feature Flags", featureFlagRepository.count() > 0, "/sc/flags"));
        items.add(new CheckItem("complianceRules", "Compliance Rules", "SC → Compliance Rules", complianceRuleRepository.count() > 0, "/sc/compliance"));
        items.add(new CheckItem("roles", "Roles & Permissions", "SC → Permission Mgmt", roleRepository.count() > 0, "/sc/permissions"));

        long completed = items.stream().filter(CheckItem::completed).count();
        return Result.ok(new InitStatusResp(items, completed, items.size()), TraceContext.getOrCreate());
    }

    public record CheckItem(String key, String name, String location, boolean completed, String path) {}
    public record InitStatusResp(List<CheckItem> items, long completed, long total) {}
}
