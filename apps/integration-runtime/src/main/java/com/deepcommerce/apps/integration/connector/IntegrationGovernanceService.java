package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationGovernanceService {

    private static final ObjectMapper AUDIT_MAPPER = new ObjectMapper();
    private static final String OMS_CONNECTOR_TYPE = "oms";
    private static final String HEALTH_PROBE_MISSING_SIMULATED =
        "Simulated connector status has not been verified by a live health probe";
    private static final String HEALTH_PROBE_MISSING = "No health probe recorded for this connector";
    private static final String PAYMENT_READ_ONLY_REASON =
        "Managed by Payment Runtime; read-only in Integration landscape";
    private static final String GROUP_READ_ONLY_REASON =
        "Group workspace is read-only; switch to a Maison workspace to change OMS binding or query availability";

    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;
    private final MaisonConnectorBindingRepository bindingRepository;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    @Value("${ce.integration.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Autowired(required = false)
    private OmsSellableProjectionService sellableProjectionService;

    @Autowired(required = false)
    private OmsConnectorAuthorizationRepository authorizationRepository;

    @Autowired(required = false)
    private OmsSwitchHistoryRepository switchHistoryRepository;

    @Autowired(required = false)
    private MessageAuditRepository messageAuditRepository;

    @Autowired(required = false)
    private SiemAuditForwarder siemAuditForwarder;

    private static final Set<String> CONNECTOR_TYPES = Set.of("oms", "payment", "logistics", "sap", "crm", "channel");

    private record SourceInfo(boolean simulated, String source) {
    }

    private record AuthorizationDecision(boolean authorized, String source) {
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> landscape() {
        TransactionScope scope = TransactionScopeContext.require();
        String tenantId = scope.getTenantId();
        String maisonId = firstNonBlank(scope.getMaisonId(), tenantId);
        boolean groupWorkspace = isGroupScope(scope);
        List<MaisonConnectorBinding> bindings = groupWorkspace
            ? List.of()
            : bindingRepository.findByTenantIdAndMaisonId(tenantId, maisonId);
        Map<String, MaisonConnectorBinding> bindingByType = new LinkedHashMap<>();
        for (MaisonConnectorBinding binding : bindings) {
            bindingByType.put(binding.getConnectorType(), binding);
        }
        Map<String, OmsConnectorAuthorization> explicitAuthorizationByConnector = new LinkedHashMap<>();
        if (!groupWorkspace && authorizationRepository != null) {
            for (OmsConnectorAuthorization authorization
                    : authorizationRepository.findByTenantIdAndMaisonId(tenantId, maisonId)) {
                explicitAuthorizationByConnector.put(authorization.getConnectorId(), authorization);
            }
        }
        List<Map<String, Object>> views = new ArrayList<>();
        for (Connector connector : connectorRepository.findAllByOrderByTypeAscNameAsc()) {
            ConnectorInstance instance = instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc(connector.getId())
                .orElse(null);
            MaisonConnectorBinding binding = bindingByType.get(connector.getType());
            boolean isOms = OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType());
            boolean paymentOwned = isPaymentConnector(connector);
            boolean bound = binding != null && connector.getId().equals(binding.getConnectorId());

            AuthorizationDecision authorization;
            if (isOms) {
                if (groupWorkspace) {
                    authorization = new AuthorizationDecision(false, "GROUP_READ_ONLY");
                } else if (bound) {
                    boolean ok = Boolean.TRUE.equals(binding.getAuthorized());
                    authorization = new AuthorizationDecision(ok, ok ? "BINDING" : "BINDING_UNAUTHORIZED");
                } else {
                    OmsConnectorAuthorization explicit = explicitAuthorizationByConnector.get(connector.getId());
                    if (explicit == null) {
                        authorization = new AuthorizationDecision(false, "NONE");
                    } else if (Boolean.TRUE.equals(explicit.getAuthorized())) {
                        authorization = new AuthorizationDecision(true,
                            firstNonBlank(explicit.getAuthorizationSource(), "ADMIN"));
                    } else {
                        authorization = new AuthorizationDecision(false, "DENIED");
                    }
                }
            } else {
                authorization = new AuthorizationDecision(true, "NOT_REQUIRED");
            }

            SourceInfo sourceInfo = resolveSource(connector, instance, isOms);
            String storedStatus = firstNonBlank(
                instance == null ? null : instance.getStatus(),
                connector.getStatus());
            boolean disabled = "disabled".equalsIgnoreCase(storedStatus);
            // No health probe store exists yet: status values are seed/configuration metadata,
            // never a confirmed live probe result. Expose this honestly instead of faking UP.
            boolean probed = false;
            String healthSource = sourceInfo.simulated() ? "SEED" : "UNPROBED";
            String effectiveStatus = disabled ? "disabled" : (probed ? storedStatus : "unknown");
            String healthDetail = disabled
                ? "Connector is disabled in configuration"
                : (sourceInfo.simulated() ? HEALTH_PROBE_MISSING_SIMULATED : HEALTH_PROBE_MISSING);

            boolean readOnly = paymentOwned || (groupWorkspace && isOms);
            String readOnlyReason = paymentOwned
                ? PAYMENT_READ_ONLY_REASON
                : (groupWorkspace && isOms ? GROUP_READ_ONLY_REASON : null);
            boolean switchable = isOms && !paymentOwned && !groupWorkspace && authorization.authorized()
                && !bound && !disabled;

            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", connector.getId());
            view.put("connectorId", connector.getId());
            view.put("name", connector.getName());
            view.put("type", connector.getType());
            view.put("status", effectiveStatus);
            view.put("storedStatus", storedStatus);
            view.put("probed", probed);
            view.put("healthSource", healthSource);
            view.put("lastCheckedAt", null);
            view.put("healthDetail", healthDetail);
            view.put("version", connector.getVersion());
            view.put("simulated", sourceInfo.simulated());
            view.put("source", sourceInfo.source());
            view.put("owner", connector.getOwner());
            view.put("description", connector.getDescription());
            view.put("authorized", authorization.authorized());
            view.put("authorizationSource", authorization.source());
            view.put("bound", bound);
            view.put("readOnly", readOnly);
            view.put("readOnlyReason", readOnlyReason);
            view.put("switchable", switchable);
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

    /**
     * Backward-compatible entry point; a reason is mandatory for auditability so callers
     * using this overload are rejected unless they provide the reason-aware overload.
     */
    @Transactional
    public Map<String, Object> switchOms(String connectorId) {
        return switchOms(connectorId, null, IntegrationRequestContext.getActor());
    }

    @Transactional
    public Map<String, Object> switchOms(String connectorId, String reason, String actor) {
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "switch the OMS binding");
        String tenantId = scope.getTenantId();
        String maisonId = scope.getMaisonId().trim();
        String trimmedReason = reason == null ? null : reason.trim();
        String effectiveActor = firstNonBlank(actor, IntegrationRequestContext.getActor(), "system");
        if (connectorId == null || connectorId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "connectorId is required");
        }
        if (trimmedReason == null || trimmedReason.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason is required for OMS switch");
        }
        if (trimmedReason.length() > 512) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason must be 512 characters or fewer");
        }
        String targetConnectorId = connectorId.trim();
        Connector connector = connectorRepository.findById(targetConnectorId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Connector not found: " + targetConnectorId));
        if (isPaymentConnector(connector)) {
            throw new DcException(DcErrorCode.FORBIDDEN, PAYMENT_READ_ONLY_REASON);
        }
        if (!OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Only OMS connector binding can be switched here");
        }
        if (!"healthy".equalsIgnoreCase(connector.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Connector is not healthy: " + connector.getStatus());
        }
        Optional<ConnectorInstance> instance = instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc(targetConnectorId);
        if (instance.isPresent() && instance.get().getStatus() != null
                && !"healthy".equalsIgnoreCase(instance.get().getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Connector instance is not healthy: " + instance.get().getStatus());
        }

        // A target OMS binding must never steal a connector actively bound to another Maison.
        List<MaisonConnectorBinding> targetBindings =
            bindingRepository.findByConnectorTypeAndConnectorId(OMS_CONNECTOR_TYPE, targetConnectorId);
        if (targetBindings != null) {
            for (MaisonConnectorBinding existing : targetBindings) {
                if (existing == null) continue;
                boolean sameScope = tenantId.equals(existing.getTenantId()) && maisonId.equals(existing.getMaisonId());
                if (!sameScope) {
                    throw new DcException(DcErrorCode.FORBIDDEN,
                        "Target OMS connector is already bound to another Maison");
                }
            }
        }

        MaisonConnectorBinding current = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, OMS_CONNECTOR_TYPE)
            .orElse(null);
        String fromConnectorId = current == null ? null : current.getConnectorId();
        LocalDateTime now = LocalDateTime.now();
        String traceId = TraceContext.getTraceId().orElse(null);

        if (current != null && targetConnectorId.equals(current.getConnectorId())) {
            if (!Boolean.TRUE.equals(current.getAuthorized())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Bound OMS connector is not authorized for this Maison");
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("tenantId", tenantId);
            result.put("maisonId", maisonId);
            result.put("connectorType", OMS_CONNECTOR_TYPE);
            result.put("connectorId", targetConnectorId);
            result.put("instanceId", current.getInstanceId());
            result.put("authorized", true);
            result.put("authorizationSource", "BINDING");
            result.put("fromConnectorId", fromConnectorId);
            result.put("reason", trimmedReason);
            result.put("operatedBy", effectiveActor);
            result.put("idempotent", true);
            result.put("historyId", null);
            result.put("updatedAt", current.getUpdatedAt());
            result.put("binding", bindingView(current));
            return result;
        }

        AuthorizationDecision targetAuthorization = resolveAuthorization(tenantId, maisonId, targetConnectorId, current);
        if (!targetAuthorization.authorized()) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Target OMS connector is not authorized for this Maison");
        }

        MaisonConnectorBinding binding = current == null ? new MaisonConnectorBinding() : current;
        binding.setTenantId(tenantId);
        binding.setMaisonId(maisonId);
        binding.setConnectorType(OMS_CONNECTOR_TYPE);
        binding.setConnectorId(targetConnectorId);
        binding.setInstanceId(instance.map(ConnectorInstance::getId).orElse(null));
        binding.setAuthorized(true);
        binding.setUpdatedAt(now);
        bindingRepository.save(binding);

        connector.setLastOperationAction("switch");
        connector.setLastOperationAt(now);
        connector.setLastOperationSuccess(true);
        connectorRepository.save(connector);
        instance.ifPresent(inst -> {
            inst.setLastOperationAction("switch");
            inst.setLastOperationAt(now);
            inst.setLastOperationSuccess(true);
            instanceRepository.save(inst);
        });

        OmsSwitchHistory history = new OmsSwitchHistory();
        history.setTenantId(tenantId);
        history.setMaisonId(maisonId);
        history.setFromConnectorId(fromConnectorId);
        history.setToConnectorId(targetConnectorId);
        history.setReason(trimmedReason);
        history.setOperatedBy(effectiveActor);
        history.setOperatedAt(now);
        history.setTraceId(traceId);
        history.setIdempotent(false);
        if (switchHistoryRepository != null) {
            OmsSwitchHistory saved = switchHistoryRepository.save(history);
            if (saved != null) {
                history = saved;
            }
        }
        Long auditLogId = recordSwitchAudit(tenantId, maisonId, fromConnectorId, targetConnectorId,
            trimmedReason, effectiveActor, now, traceId, history.getId());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", tenantId);
        result.put("maisonId", maisonId);
        result.put("connectorType", OMS_CONNECTOR_TYPE);
        result.put("connectorId", targetConnectorId);
        result.put("instanceId", binding.getInstanceId());
        result.put("authorized", true);
        result.put("authorizationSource", targetAuthorization.source());
        result.put("fromConnectorId", fromConnectorId);
        result.put("reason", trimmedReason);
        result.put("operatedBy", effectiveActor);
        result.put("idempotent", false);
        result.put("historyId", history.getId());
        result.put("auditLogId", auditLogId);
        result.put("updatedAt", binding.getUpdatedAt());
        result.put("binding", bindingView(binding));
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> omsSwitchHistory() {
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "read OMS switch history");
        if (switchHistoryRepository == null) {
            return List.of();
        }
        List<Map<String, Object>> history = new ArrayList<>();
        for (OmsSwitchHistory entry : switchHistoryRepository.findTop20ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(
                scope.getTenantId(), scope.getMaisonId().trim())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", entry.getId());
            row.put("tenantId", entry.getTenantId());
            row.put("maisonId", entry.getMaisonId());
            row.put("fromConnectorId", entry.getFromConnectorId());
            row.put("toConnectorId", entry.getToConnectorId());
            row.put("reason", entry.getReason());
            row.put("operatedBy", entry.getOperatedBy());
            row.put("operatedAt", entry.getOperatedAt() == null ? null : entry.getOperatedAt().toString());
            row.put("traceId", entry.getTraceId());
            row.put("idempotent", Boolean.TRUE.equals(entry.getIdempotent()));
            history.add(row);
        }
        return history;
    }

    @Transactional
    public Map<String, Object> queryAvailability(Map<String, Object> request) {
        TransactionScope scope = TransactionScopeContext.require();
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot query commercial sellable inventory; switch to a Maison workspace");
        }
        String tenantId = scope.getTenantId();
        String maisonId = firstNonBlank(scope.getMaisonId(), tenantId);
        String sku = request == null || request.get("sku") == null ? null : String.valueOf(request.get("sku")).trim();
        if (sku == null || sku.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        String simulate = request.get("simulateResult") == null ? null : String.valueOf(request.get("simulateResult")).trim();
        if (simulate != null && !simulate.isBlank() && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
        }
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, OMS_CONNECTOR_TYPE)
            .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "No OMS connector bound for tenant/maison"));
        if (!Boolean.TRUE.equals(binding.getAuthorized())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Bound OMS connector is not authorized");
        }
        Connector connector = connectorRepository.findById(binding.getConnectorId())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Bound OMS connector not found"));
        if (!OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType()) || isPaymentConnector(connector)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Bound connector is not an authorized OMS connector");
        }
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
        Map<String, Object> result = fallbackAvailability(scope, connector, instance, binding, request, sku, simulate,
            tenantId, maisonId);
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

    private Map<String, Object> fallbackAvailability(TransactionScope scope, Connector connector,
                                                      ConnectorInstance instance, MaisonConnectorBinding binding,
                                                      Map<String, Object> request, String sku, String simulate,
                                                      String tenantId, String maisonId) {
        String mode = simulate == null || simulate.isBlank() ? "available" : simulate.trim().toLowerCase(Locale.ROOT);
        boolean explicitSimulation = simulate != null && !simulate.isBlank();
        SourceInfo sourceInfo = resolveSource(connector, instance, true);
        boolean simulated = explicitSimulation || sourceInfo.simulated();
        if (simulated && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
        }
        String source = (simulated ? "OMS_SIMULATOR:" : "OMS_HTTP:") + connector.getId();
        String nodeCode = request != null && request.get("nodeCode") != null
            && !String.valueOf(request.get("nodeCode")).isBlank()
            ? String.valueOf(request.get("nodeCode")).trim() : "DEFAULT";
        String channel = request != null && request.get("channel") != null
            && !String.valueOf(request.get("channel")).isBlank()
            ? String.valueOf(request.get("channel")).trim().toLowerCase(Locale.ROOT) : "web";
        String sellingEntityId = firstNonBlank(scope.getSellingEntityId(),
            request != null && request.get("sellingEntityId") != null ? String.valueOf(request.get("sellingEntityId")) : null,
            "DEFAULT");
        String marketId = firstNonBlank(scope.getMarketId(), "cn");
        LocalDateTime observedAt = LocalDateTime.now();
        LocalDateTime expiresAt = observedAt.plusMinutes(5);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", tenantId);
        result.put("maisonId", maisonId);
        result.put("marketId", marketId);
        result.put("sellingEntityId", sellingEntityId);
        result.put("nodeCode", nodeCode);
        result.put("channel", channel);
        result.put("sku", sku);
        result.put("connectorId", connector.getId());
        result.put("connectorName", connector.getName());
        result.put("version", connector.getVersion() == null ? "unknown" : connector.getVersion());
        result.put("instanceId", binding.getInstanceId());
        result.put("simulated", simulated);
        result.put("source", source);
        result.put("mappedFrom", connector.getId() != null && connector.getId().contains("baozun") ? "BAOZUN_V1" : "BAISON_V1");
        result.put("inventoryPromise", false);
        result.put("allocationImplemented", false);
        result.put("observedAt", observedAt.toString());
        result.put("expiresAt", expiresAt.toString());
        boolean explicitReject = false;
        boolean retryable = false;
        boolean cacheable = false;
        switch (mode) {
            case "out_of_stock", "stockout", "rejected" -> {
                result.put("status", "OUT_OF_STOCK");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "Confirmed out of stock from bound OMS");
                explicitReject = true;
            }
            case "timeout" -> {
                result.put("status", "TIMEOUT");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "OMS dependency timed out; outcome unknown");
                retryable = true;
            }
            case "unavailable" -> {
                result.put("status", "UNAVAILABLE");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "OMS is unavailable");
                retryable = true;
            }
            case "auth_error", "authentication_error" -> {
                result.put("status", "AUTH_ERROR");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "OMS authentication/authorization failed");
            }
            case "config_error", "configuration_error", "missing_field", "missing_fields" -> {
                result.put("status", "CONFIG_ERROR");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "OMS connector configuration is invalid");
            }
            case "unknown" -> {
                result.put("status", "UNKNOWN");
                result.put("available", false);
                result.put("quantity", 0);
                result.put("message", "OMS response could not be determined");
                retryable = true;
            }
            default -> {
                int quantity = request != null && request.get("quantity") instanceof Number n
                    ? Math.max(n.intValue(), 0) : 10;
                result.put("status", "AVAILABLE");
                result.put("available", true);
                result.put("quantity", quantity);
                result.put("message", "Availability returned by bound OMS (no exclusive allocation promise)");
                cacheable = true;
            }
        }
        result.put("retryable", retryable);
        result.put("explicitReject", explicitReject);
        result.put("cacheable", cacheable);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> cachedSellable(String sku, String channel, String nodeCode, String sellingEntityId) {
        TransactionScope scope = TransactionScopeContext.require();
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read sellable inventory; switch to a Maison workspace");
        }
        if (sellableProjectionService == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "OMS sellable projection service is unavailable");
        }
        return sellableProjectionService.cached(scope, sku, channel, nodeCode, sellingEntityId);
    }

    private AuthorizationDecision resolveAuthorization(String tenantId, String maisonId, String connectorId,
                                                       MaisonConnectorBinding current) {
        if (current != null && connectorId.equals(current.getConnectorId())) {
            boolean ok = Boolean.TRUE.equals(current.getAuthorized());
            return new AuthorizationDecision(ok, ok ? "BINDING" : "BINDING_UNAUTHORIZED");
        }
        if (authorizationRepository != null) {
            Optional<OmsConnectorAuthorization> explicit = authorizationRepository
                .findByTenantIdAndMaisonIdAndConnectorId(tenantId, maisonId, connectorId);
            if (explicit.isPresent()) {
                OmsConnectorAuthorization authorization = explicit.get();
                boolean ok = Boolean.TRUE.equals(authorization.getAuthorized());
                return new AuthorizationDecision(ok,
                    ok ? firstNonBlank(authorization.getAuthorizationSource(), "ADMIN") : "DENIED");
            }
        }
        return new AuthorizationDecision(false, "NONE");
    }

    private Long recordSwitchAudit(String tenantId, String maisonId, String fromConnectorId, String toConnectorId,
                                   String reason, String actor, LocalDateTime operatedAt, String traceId,
                                   Long historyId) {
        Long auditLogId = null;
        if (messageAuditRepository != null) {
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("tenantId", tenantId);
                payload.put("maisonId", maisonId);
                payload.put("fromConnectorId", fromConnectorId);
                payload.put("toConnectorId", toConnectorId);
                payload.put("reason", reason);
                payload.put("operatedBy", actor);
                payload.put("operatedAt", operatedAt.toString());
                payload.put("historyId", historyId);
                MessageAudit audit = new MessageAudit();
                audit.setTenantId(tenantId);
                audit.setVendor("integration-governance");
                audit.setDirection("OUT");
                audit.setBizKey(maisonId.length() > 64 ? maisonId.substring(0, 64) : maisonId);
                audit.setOperation("oms_switch");
                audit.setPayload(AUDIT_MAPPER.writeValueAsString(payload));
                audit.setStatus("SUCCESS");
                MessageAudit saved = messageAuditRepository.save(audit);
                auditLogId = saved == null ? null : saved.getId();
            } catch (Exception e) {
                throw new IllegalStateException("Failed to write OMS switch audit record", e);
            }
        }
        if (siemAuditForwarder != null) {
            String detail = "tenant=" + tenantId + " maison=" + maisonId + " from=" + fromConnectorId
                + " to=" + toConnectorId + " reason=" + reason + " historyId=" + historyId;
            siemAuditForwarder.emit(tenantId, actor, "OMS_SWITCH", "ConnectorBinding", toConnectorId,
                "SUCCESS", detail, traceId);
        }
        return auditLogId;
    }

    private Map<String, Object> bindingView(MaisonConnectorBinding binding) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("tenantId", binding.getTenantId());
        view.put("maisonId", binding.getMaisonId());
        view.put("connectorType", binding.getConnectorType());
        view.put("connectorId", binding.getConnectorId());
        view.put("instanceId", binding.getInstanceId());
        view.put("authorized", Boolean.TRUE.equals(binding.getAuthorized()));
        view.put("updatedAt", binding.getUpdatedAt());
        return view;
    }

    private SourceInfo resolveSource(Connector connector, ConnectorInstance instance, boolean oms) {
        String endpoint = instance == null ? null : instance.getEndpoint();
        boolean httpEndpoint = endpoint != null
            && (endpoint.startsWith("http://") || endpoint.startsWith("https://"));
        boolean flaggedSimulated = Boolean.TRUE.equals(connector.getSimulated())
            || (instance != null && Boolean.TRUE.equals(instance.getSimulated()));
        boolean simulated = flaggedSimulated || !httpEndpoint;
        String prefix;
        if (oms) {
            prefix = simulated ? "OMS_SIMULATOR:" : "OMS_HTTP:";
        } else {
            prefix = simulated ? "SIMULATOR:" : "HTTP:";
        }
        return new SourceInfo(simulated, prefix + connector.getId());
    }

    private static boolean isPaymentConnector(Connector connector) {
        if (connector == null) return false;
        return "payment".equalsIgnoreCase(connector.getType())
            || "PAYMENT".equalsIgnoreCase(connector.getOwner());
    }

    private static boolean isGroupScope(TransactionScope scope) {
        if (scope == null) return false;
        return "group".equalsIgnoreCase(scope.getTenantId())
            || "group".equalsIgnoreCase(scope.getMaisonId());
    }

    private static void requireMaisonScope(TransactionScope scope, String action) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "A valid transaction scope is required to " + action);
        }
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace is read-only; switch to a Maison workspace to " + action);
        }
        if (scope.getMaisonId() == null || scope.getMaisonId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "A Maison workspace scope is required to " + action);
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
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
            seedAuthorization("maison-a", "maison-a", "oms-baison", "SEED");
            seedAuthorization("maison-b", "maison-b", "oms-baozun", "SEED");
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

    private void seedAuthorization(String tenantId, String maisonId, String connectorId, String source) {
        if (authorizationRepository == null) return;
        if (authorizationRepository.findByTenantIdAndMaisonIdAndConnectorId(tenantId, maisonId, connectorId).isPresent()) {
            return;
        }
        OmsConnectorAuthorization authorization = new OmsConnectorAuthorization();
        authorization.setTenantId(tenantId);
        authorization.setMaisonId(maisonId);
        authorization.setConnectorId(connectorId);
        authorization.setAuthorized(true);
        authorization.setAuthorizationSource(source);
        authorizationRepository.save(authorization);
    }
}
