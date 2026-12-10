package com.deepcommerce.adapterframework.web;

import com.deepcommerce.adapterframework.application.service.FieldMappingService;
import com.deepcommerce.adapterframework.domain.entity.FieldMapping;
import com.deepcommerce.adapterframework.spi.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/adapters")
@RequiredArgsConstructor
public class AdapterController {
    private final AdapterRegistry registry;
    private final FieldMappingService fieldMappingService;

    @GetMapping
    public List<AdapterInfo> listAll() {
        return registry.listAll();
    }

    @GetMapping("/{vendor}")
    public AdapterInfo getInfo(@PathVariable String vendor) {
        return registry.getInfo(vendor);
    }

    @PostMapping("/{vendor}/weight")
    public Map<String, String> updateWeight(@PathVariable String vendor, @RequestBody Map<String, Double> body) {
        Double weight = body.get("weight");
        if (weight == null) {
            return Map.of("error", "weight is required");
        }
        registry.updateWeight(vendor, weight);
        return Map.of("vendor", vendor, "weight", String.valueOf(weight));
    }

    @GetMapping("/oms")
    public List<String> listOmsVendors() {
        return registry.listOmsVendors();
    }

    @PostMapping("/oms/{vendor}/handoff")
    public Map<String, String> handoff(@PathVariable String vendor, @RequestBody Map<String, Object> order) {
        OmsAdapter adapter = registry.getOms(vendor);
        if (adapter == null) {
            return Map.of("error", "Vendor not found: " + vendor);
        }
        String result = adapter.handoff(order);
        return Map.of("vendor", vendor, "result", result);
    }

    @GetMapping("/oms/{vendor}/health")
    public Map<String, String> omsHealth(@PathVariable String vendor) {
        OmsAdapter adapter = registry.getOms(vendor);
        if (adapter == null) {
            return Map.of("status", "DOWN", "vendor", vendor, "reason", "Not registered");
        }
        return Map.of("status", adapter.health(), "vendor", vendor);
    }

    @GetMapping("/pay")
    public List<String> listPayProviders() {
        return registry.listPayProviders();
    }

    @PostMapping("/pay/{provider}/create")
    public Map<String, String> createPayment(@PathVariable String provider, @RequestBody Object request) {
        PayAdapter adapter = registry.getPay(provider);
        if (adapter == null) {
            return Map.of("error", "Provider not found: " + provider);
        }
        String result = adapter.createPayment(request);
        return Map.of("provider", provider, "result", result);
    }

    @GetMapping("/pay/{provider}/health")
    public Map<String, String> payHealth(@PathVariable String provider) {
        PayAdapter adapter = registry.getPay(provider);
        if (adapter == null) {
            return Map.of("status", "DOWN", "provider", provider, "reason", "Not registered");
        }
        return Map.of("status", adapter.health(), "provider", provider);
    }

    @GetMapping("/crm")
    public List<String> listCrmVendors() {
        return registry.listCrmVendors();
    }

    @PostMapping("/crm/{vendor}/syncContact")
    public Map<String, String> syncContact(@PathVariable String vendor, @RequestBody Map<String, Object> request) {
        CrmAdapter adapter = registry.getCrm(vendor);
        if (adapter == null) {
            return Map.of("error", "Vendor not found: " + vendor);
        }
        String customerId = (String) request.get("customerId");
        String result = adapter.syncContact(customerId, request);
        return Map.of("vendor", vendor, "result", result);
    }

    @GetMapping("/crm/{vendor}/health")
    public Map<String, String> crmHealth(@PathVariable String vendor) {
        CrmAdapter adapter = registry.getCrm(vendor);
        if (adapter == null) {
            return Map.of("status", "DOWN", "vendor", vendor, "reason", "Not registered");
        }
        return Map.of("status", adapter.health(), "vendor", vendor);
    }

    @GetMapping("/logi")
    public List<String> listLogiProviders() {
        return registry.listLogiProviders();
    }

    @PostMapping("/logi/{provider}/waybill")
    public Map<String, String> createWaybill(@PathVariable String provider, @RequestBody Object request) {
        LogiAdapter adapter = registry.getLogi(provider);
        if (adapter == null) {
            return Map.of("error", "Provider not found: " + provider);
        }
        String result = adapter.createWaybill(request);
        return Map.of("provider", provider, "result", result);
    }

    @GetMapping("/logi/{provider}/health")
    public Map<String, String> logiHealth(@PathVariable String provider) {
        LogiAdapter adapter = registry.getLogi(provider);
        if (adapter == null) {
            return Map.of("status", "DOWN", "provider", provider, "reason", "Not registered");
        }
        return Map.of("status", adapter.health(), "provider", provider);
    }

    @GetMapping("/field-mappings")
    public List<FieldMapping> listMappings(@RequestParam(required = false) String adapterType,
                                            @RequestParam(required = false) String vendor) {
        return fieldMappingService.list(adapterType, vendor);
    }

    @PostMapping("/field-mappings")
    public FieldMapping saveMapping(@RequestBody FieldMapping mapping) {
        return fieldMappingService.save(mapping);
    }

    @DeleteMapping("/field-mappings/{id}")
    public Map<String, String> deleteMapping(@PathVariable Long id) {
        fieldMappingService.delete(id);
        return Map.of("deleted", String.valueOf(id));
    }
}
