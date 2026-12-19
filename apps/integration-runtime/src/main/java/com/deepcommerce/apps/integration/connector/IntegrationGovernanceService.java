package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationGovernanceService {

    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;
    private final MaisonConnectorBindingRepository bindingRepository;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    @Value("${ce.integration.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Autowired(required = false)
    private OmsSellableProjectionService sellableProjectionService;

    private static final Set<String> CONNECTOR_TYPES = Set.of("oms", "payment", "logistics", "sap", "crm", "channel");

    @Transactional(readOnly = true)
    public List<Map<String, Object>> landscape() {
        TransactionScope scope = TransactionScopeContext.require();
        String tenantId = scope.getTenantId();
        String maisonId = scope.getMaisonId() == null ? tenantId : scope.getMaisonId();
        List<MaisonConnectorBinding> bindings = bindingRepository.findByTenantIdAndMaisonId(tenantId, maisonId);
        Map<String, MaisonConnectorBinding> bindingByType = new LinkedHashMap<>();
        for (MaisonConnectorBinding binding : bindings) {
            bindingByType.put(binding.getConnectorType(), binding);
        }
        List<Map<String, Object>> views = new ArrayList<>();
        for (Connector connector : connectorRepository.findAllByOrderByTypeAscNameAsc()) {
            ConnectorInstance instance = instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc(connector.getId()).orElse(null);
            MaisonConnectorBinding binding = bindingByType.get(connector.getType());
            boolean isOms = "oms".equalsIgnoreCase(connector.getType());
            boolean bound = binding != null && connector.getId().equals(binding.getConnectorId());
            boolean authorized = !isOms || binding == null || "INTEGRATION".equalsIgnoreCase(connector.getOwner());
            if (isOms) {
                authorized = true;
                if (bound) {
                    authorized = Boolean.TRUE.equals(binding.getAuthorized());
                }
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", connector.getId());
            view.put("connectorId", connector.getId());
            view.put("name", connector.getName());
            view.put("type", connector.getType());
            view.put("status", instance == null ? connector.getStatus() : instance.getStatus());
            view.put("version", connector.getVersion());
            view.put("simulated", Boolean.TRUE.equals(connector.getSimulated()));
            view.put("owner", connector.getOwner());
            view.put("description", connector.getDescription());
            view.put("authorized", authorized);
            view.put("bound", bound);
            view.put("instanceId", instance == null ? null : instance.getId());
            view.put("environment", instance == null ? null : instance.getEnvironment());
            String action = connector.getLastOperationAction() != null ? connector.getLastOperationAction()
                : (binding != null && isOms && bound ? "binding" : null);
            LocalDateTime at = connector.getLastOperationAt() != null ? connector.getLastOperationAt()
                : (binding != null && isOms && bound ? binding.getUpdatedAt() : null);
            Boolean success = connector.getLastOperationSuccess() != null ? connector.getLastOperationSuccess()
                : (binding != null && isOms && bound ? Boolean.TRUE : null);
            if (action != null) {
                Map<String, Object> last = new LinkedHashMap<>();
                last.put("action", action);
                last.put("timestamp", at == null ? null : at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
                last.put("success", Boolean.TRUE.equals(success));
                view.put("lastOperation", last);
            }
            views.add(view);
        }
        return views;
    }

    @Transactional
    public Map<String, Object> switchOms(String connectorId) {
        TransactionScope scope = TransactionScopeContext.require();
        String tenantId = scope.getTenantId();
        String maisonId = scope.getMaisonId() == null ? tenantId : scope.getMaisonId();
        if (connectorId == null || connectorId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "connectorId is required");
        }
        Connector connector = connectorRepository.findById(connectorId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Connector not found: " + connectorId));
        if (!"oms".equalsIgnoreCase(connector.getType())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Only OMS connector binding can be switched here");
        }
        if (!"healthy".equalsIgnoreCase(connector.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Connector is not healthy: " + connector.getStatus());
        }
        Optional<ConnectorInstance> instance = instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc(connectorId);
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, "oms")
            .orElseGet(MaisonConnectorBinding::new);
        binding.setTenantId(tenantId);
        binding.setMaisonId(maisonId);
        binding.setConnectorType("oms");
        binding.setConnectorId(connectorId);
        binding.setInstanceId(instance.map(ConnectorInstance::getId).orElse(null));
        binding.setAuthorized(true);
        bindingRepository.save(binding);
        connector.setLastOperationAction("switch");
        connector.setLastOperationAt(LocalDateTime.now());
        connector.setLastOperationSuccess(true);
        connectorRepository.save(connector);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", tenantId);
        result.put("maisonId", maisonId);
        result.put("connectorType", "oms");
        result.put("connectorId", connectorId);
        result.put("instanceId", binding.getInstanceId());
        result.put("authorized", true);
        result.put("updatedAt", binding.getUpdatedAt());
        return result;
    }

    @Transactional
    public Map<String, Object> queryAvailability(Map<String, Object> request) {
        TransactionScope scope = TransactionScopeContext.require();
        String tenantId = scope.getTenantId();
        String maisonId = scope.getMaisonId() == null ? tenantId : scope.getMaisonId();
        String sku = request == null || request.get("sku") == null ? null : String.valueOf(request.get("sku")).trim();
        if (sku == null || sku.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        String simulate = request.get("simulateResult") == null ? null : String.valueOf(request.get("simulateResult")).trim();
        if (simulate != null && !simulate.isBlank() && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
        }
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, "oms")
            .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "No OMS connector bound for tenant/maison"));
        if (!Boolean.TRUE.equals(binding.getAuthorized())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Bound OMS connector is not authorized");
        }
        Connector connector = connectorRepository.findById(binding.getConnectorId())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Bound OMS connector not found"));
        ConnectorInstance instance = binding.getInstanceId() == null ? null
            : instanceRepository.findById(binding.getInstanceId()).orElse(null);
        if (sellableProjectionService != null) {
            Map<String, Object> result = sellableProjectionService.query(scope, connector, instance, request);
            boolean success = "AVAILABLE".equals(String.valueOf(result.get("status")));
            connector.setLastOperationAction("availability");
            connector.setLastOperationAt(LocalDateTime.now());
            connector.setLastOperationSuccess(success);
            connectorRepository.save(connector);
            if (instance != null) {
                instance.setLastOperationAction("availability");
                instance.setLastOperationAt(LocalDateTime.now());
                instance.setLastOperationSuccess(success);
                instanceRepository.save(instance);
            }
            return result;
        }
        String mode = simulate == null || simulate.isBlank() ? "available" : simulate.trim().toLowerCase();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", tenantId);
        result.put("maisonId", maisonId);
        result.put("sku", sku);
        result.put("connectorId", connector.getId());
        result.put("connectorName", connector.getName());
        result.put("version", connector.getVersion());
        result.put("instanceId", binding.getInstanceId());
        result.put("simulated", Boolean.TRUE.equals(connector.getSimulated()));
        result.put("observedAt", LocalDateTime.now().toString());
        result.put("expiresAt", LocalDateTime.now().plusMinutes(5).toString());
        boolean success;
        switch (mode) {
            case "out_of_stock", "stockout" -> {
                result.put("status", "OUT_OF_STOCK");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "Confirmed out of stock from bound OMS");
                success = true;
            }
            case "timeout" -> {
                result.put("status", "TIMEOUT");
                result.put("available", false);
                result.put("retryable", true);
                result.put("message", "OMS dependency timed out; outcome unknown");
                success = false;
            }
            case "unavailable" -> {
                result.put("status", "UNAVAILABLE");
                result.put("available", false);
                result.put("retryable", true);
                result.put("message", "OMS is unavailable");
                success = false;
            }
            case "auth_error", "authentication_error" -> {
                result.put("status", "AUTH_ERROR");
                result.put("available", false);
                result.put("message", "OMS authentication/authorization failed");
                success = false;
            }
            case "config_error", "configuration_error" -> {
                result.put("status", "CONFIG_ERROR");
                result.put("available", false);
                result.put("message", "OMS connector configuration is invalid");
                success = false;
            }
            case "unknown" -> {
                result.put("status", "UNKNOWN");
                result.put("available", false);
                result.put("message", "OMS response could not be determined");
                success = false;
            }
            default -> {
                int quantity = request != null && request.get("quantity") != null
                    ? ((Number) request.get("quantity")).intValue() : 10;
                result.put("status", "AVAILABLE");
                result.put("available", true);
                result.put("quantity", Math.max(quantity, 0));
                result.put("message", "Availability returned by bound OMS (no exclusive allocation promise)");
                success = true;
            }
        }
        connector.setLastOperationAction("availability");
        connector.setLastOperationAt(LocalDateTime.now());
        connector.setLastOperationSuccess(success);
        connectorRepository.save(connector);
        if (instance != null) {
            instance.setLastOperationAction("availability");
            instance.setLastOperationAt(LocalDateTime.now());
            instance.setLastOperationSuccess(success);
            instanceRepository.save(instance);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> cachedSellable(String sku, String channel, String nodeCode, String sellingEntityId) {
        TransactionScope scope = TransactionScopeContext.require();
        if (sellableProjectionService == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "OMS sellable projection service is unavailable");
        }
        return sellableProjectionService.cached(scope, sku, channel, nodeCode, sellingEntityId);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedWhenEnabled() {
        if (!syntheticEnabled) {
            return;
        }
        try {
            seedConnector("oms-baison", "OMS-Baison", "oms", "2.1.0", "healthy", true, "INTEGRATION",
                "Synthetic OMS A connector for non-production simulation");
            seedConnector("oms-baozun", "OMS-Baozun", "oms", "1.8.3", "healthy", true, "INTEGRATION",
                "Synthetic OMS B connector for non-production simulation");
            seedConnector("sap-po", "SAP-PO", "sap", "4.0.0", "healthy", true, "INTEGRATION",
                "Read-only enterprise master data reference connector");
            seedConnector("crm-webpower", "Webpower", "crm", "1.0.0", "disabled", true, "INTEGRATION",
                "CRM connector disabled in local synthetic environment");
            seedConnector("logi-sf", "SF Express", "logistics", "1.2.0", "healthy", true, "INTEGRATION",
                "Logistics connector (synthetic)");
            seedConnector("channel-tmall", "Tmall", "channel", "2.0.0", "healthy", true, "INTEGRATION",
                "Channel adapter (synthetic)");
            seedConnector("payment-alipay", "Alipay (Payment Runtime)", "payment", "3.0.1", "healthy", true, "PAYMENT",
                "Owned by Payment Runtime; read-only in Integration landscape");
            seedConnector("payment-wechat", "WeChat Pay (Payment Runtime)", "payment", "2.5.0", "healthy", true, "PAYMENT",
                "Owned by Payment Runtime; read-only in Integration landscape");
            seedBinding("maison-a", "maison-a", "oms", "oms-baison");
            seedBinding("maison-b", "maison-b", "oms", "oms-baozun");
            log.info("[Synthetic] Integration connector landscape seed ready");
        } catch (Exception e) {
            log.warn("[Synthetic] Integration seed failed: {}", e.getMessage());
        }
    }

    private void seedConnector(String id, String name, String type, String version, String status,
                               boolean simulated, String owner, String description) {
        if (connectorRepository.existsById(id)) return;
        Connector c = new Connector();
        c.setId(id);
        c.setName(name);
        c.setType(type);
        c.setVersion(version);
        c.setStatus(status);
        c.setSimulated(simulated);
        c.setOwner(owner);
        c.setDescription(description);
        connectorRepository.save(c);
        ConnectorInstance instance = new ConnectorInstance();
        instance.setId(id + "-nonprod");
        instance.setConnectorId(id);
        instance.setEnvironment("non-prod");
        instance.setEndpoint("sim://" + id);
        instance.setStatus(status);
        instance.setVersion(version);
        instance.setSimulated(simulated);
        instanceRepository.save(instance);
    }

    private void seedBinding(String tenantId, String maisonId, String type, String connectorId) {
        if (bindingRepository.findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, type).isPresent()) {
            return;
        }
        MaisonConnectorBinding binding = new MaisonConnectorBinding();
        binding.setTenantId(tenantId);
        binding.setMaisonId(maisonId);
        binding.setConnectorType(type);
        binding.setConnectorId(connectorId);
        binding.setInstanceId(connectorId + "-nonprod");
        binding.setAuthorized(true);
        bindingRepository.save(binding);
    }
}
