package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Connector lifecycle governance: enable/disable (per instance) and retire/restore (per connector),
 * kept separate from health status. Feature-flagged (ce.integration.lifecycle.enabled, default false),
 * permission ic:adapter:lifecycle, tenant/Maison scoped, reason required, audited.
 *
 * <p>Safety gates: enabling a non-healthy live connector requires explicit acknowledgement;
 * disabling the currently bound OMS instance is rejected (switch first); retired connectors are
 * read-only. Repeated identical transitions are idempotent and do not re-audit.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationLifecycleService {

    private static final Set<String> LIFECYCLE_TYPES = Set.of("oms", "logistics", "sap", "crm", "channel");
    private static final Set<String> LIFECYCLE_ACTIONS = Set.of("enable", "disable", "retire", "restore");

    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;
    private final MaisonConnectorBindingRepository bindingRepository;
    private final ConnectorHealthCheckRepository healthCheckRepository;
    private final ConnectorOperationEventRepository operationEventRepository;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Value("${ce.integration.lifecycle.enabled:false}")
    private boolean lifecycleEnabled;

    @Transactional
    public Map<String, Object> setLifecycle(String connectorId, String instanceId, String environment,
                                            String action, String reason, boolean acknowledgeUnhealthy) {
        requireFlag();
        TransactionScope scope = TransactionScopeContext.require();
        String normalizedAction = normalizeAction(action);
        String trimmedReason = requireReason(reason);
        Connector connector = requireConfigurableConnector(connectorId);
        ConnectorInstance instance = resolveInstance(connector, instanceId, environment);

        if ("retire".equals(normalizedAction) || "restore".equals(normalizedAction)) {
            return setRetiredInternal(scope, connector, "retire".equals(normalizedAction), trimmedReason);
        }

        boolean targetEnabled = "enable".equals(normalizedAction);
        boolean currentEnabled = !Boolean.FALSE.equals(instance.getEnabled());
        if (Boolean.TRUE.equals(connector.getRetired())) {
            throw new DcException(DcErrorCode.CONFLICT, "RETIRED_READ_ONLY: retired connectors cannot change lifecycle");
        }
        if (currentEnabled == targetEnabled) {
            return result(connector, instance, currentEnabled, true);
        }

        if (targetEnabled) {
            boolean simulated = Boolean.TRUE.equals(connector.getSimulated()) || Boolean.TRUE.equals(instance.getSimulated())
                || (instance.getEndpoint() != null && instance.getEndpoint().startsWith("sim://"));
            ConnectorHealthCheck latest = healthCheckRepository
                .findTopByConnectorIdAndInstanceIdOrderByCheckedAtDescIdDesc(connector.getId(), instance.getId())
                .orElse(null);
            boolean healthy = latest != null && "healthy".equalsIgnoreCase(latest.getStatus());
            if (!simulated && !healthy && !acknowledgeUnhealthy) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "HEALTH_ACK_REQUIRED: connector is not probe-healthy; acknowledge to enable anyway");
            }
        } else {
            MaisonConnectorBinding binding = bindingRepository
                .findByTenantIdAndMaisonIdAndConnectorType(scope.getTenantId(), scope.getMaisonId(), connector.getType())
                .orElse(null);
            if (binding != null && connector.getId().equals(binding.getConnectorId())
                && (binding.getInstanceId() == null || binding.getInstanceId().isBlank()
                    || binding.getInstanceId().equals(instance.getId()))) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "BOUND_CANNOT_DISABLE: instance is the active OMS binding; switch binding first");
            }
        }

        instance.setEnabled(targetEnabled);
        instance.setLifecycleChangedAt(LocalDateTime.now());
        instance.setLifecycleChangedBy(actor());
        instanceRepository.save(instance);
        record(scope, connector, instance, normalizedAction, trimmedReason);
        return result(connector, instance, targetEnabled, false);
    }

    @Transactional
    public Map<String, Object> setRetired(String connectorId, boolean retired, String reason) {
        requireFlag();
        TransactionScope scope = TransactionScopeContext.require();
        String trimmedReason = requireReason(reason);
        Connector connector = requireConfigurableConnector(connectorId);
        return setRetiredInternal(scope, connector, retired, trimmedReason);
    }

    private Map<String, Object> setRetiredInternal(TransactionScope scope, Connector connector, boolean retired, String reason) {
        boolean current = Boolean.TRUE.equals(connector.getRetired());
        if (current == retired) {
            Map<String, Object> idempotent = new LinkedHashMap<>();
            idempotent.put("connectorId", connector.getId());
            idempotent.put("retired", current);
            idempotent.put("idempotent", true);
            return idempotent;
        }
        connector.setRetired(retired);
        connector.setRetiredAt(LocalDateTime.now());
        connector.setRetiredBy(actor());
        connectorRepository.save(connector);
        String action = retired ? "retire" : "restore";
        record(scope, connector, null, action, reason);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("connectorId", connector.getId());
        out.put("retired", retired);
        out.put("idempotent", false);
        out.put("operatedBy", actor());
        out.put("operatedAt", LocalDateTime.now().toString());
        return out;
    }

    public List<Map<String, Object>> history(String connectorId, int limit) {
        TransactionScope scope = TransactionScopeContext.require();
        int capped = Math.max(1, Math.min(limit, 100));
        List<ConnectorOperationEvent> events = operationEventRepository
            .findByTenantIdAndMaisonIdAndConnectorIdOrderByOperatedAtDescIdDesc(
                scope.getTenantId(), scope.getMaisonId(), connectorId);
        if (events.size() > capped) {
            events = events.subList(0, capped);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (ConnectorOperationEvent event : events) {
            if (!LIFECYCLE_ACTIONS.contains(String.valueOf(event.getAction()))) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", event.getId());
            row.put("connectorId", event.getConnectorId());
            row.put("action", event.getAction());
            row.put("success", event.getSuccess());
            row.put("message", event.getMessage());
            row.put("actor", event.getActor());
            row.put("traceId", event.getTraceId());
            row.put("operatedAt", event.getOperatedAt() == null ? null : event.getOperatedAt().toString());
            out.add(row);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> bulk(List<String> connectorIds, String action, String reason, boolean acknowledgeUnhealthy) {
        requireFlag();
        String normalizedAction = normalizeAction(action);
        if ("retire".equals(normalizedAction) || "restore".equals(normalizedAction)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "bulk supports enable/disable only");
        }
        String trimmedReason = requireReason(reason);
        List<Map<String, Object>> results = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;
        for (String connectorId : connectorIds) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("connectorId", connectorId);
            try {
                Map<String, Object> applied = setLifecycle(connectorId, null, null, normalizedAction, trimmedReason, acknowledgeUnhealthy);
                row.put("ok", true);
                row.put("enabled", applied.get("enabled"));
                row.put("idempotent", applied.get("idempotent"));
                succeeded++;
            } catch (DcException e) {
                row.put("ok", false);
                row.put("error", e.getMessage());
                failed++;
            }
            results.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("action", normalizedAction);
        out.put("total", connectorIds.size());
        out.put("succeeded", succeeded);
        out.put("failed", failed);
        out.put("results", results);
        return out;
    }

    private void requireFlag() {
        if (!lifecycleEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Connector lifecycle management is disabled in this environment (ce.integration.lifecycle.enabled=false)");
        }
    }

    private String normalizeAction(String action) {
        String normalized = action == null ? "" : action.trim().toLowerCase();
        if (!LIFECYCLE_ACTIONS.contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "action must be one of enable/disable/retire/restore");
        }
        return normalized;
    }

    private String requireReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason is required for lifecycle changes");
        }
        if (trimmed.length() > 500) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason must be <= 500 characters");
        }
        return trimmed;
    }

    private Connector requireConfigurableConnector(String connectorId) {
        String id = connectorId == null ? "" : connectorId.trim();
        Connector connector = connectorRepository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Connector not found: " + id));
        String type = connector.getType() == null ? "" : connector.getType().toLowerCase();
        if ("payment".equals(type) || !LIFECYCLE_TYPES.contains(type)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Lifecycle management applies to integration-owned connectors only");
        }
        return connector;
    }

    private ConnectorInstance resolveInstance(Connector connector, String instanceId, String environment) {
        if (instanceId != null && !instanceId.isBlank()) {
            ConnectorInstance instance = instanceRepository.findById(instanceId.trim())
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Connector instance not found: " + instanceId));
            if (!connector.getId().equals(instance.getConnectorId())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Instance does not belong to connector " + connector.getId());
            }
            return instance;
        }
        List<ConnectorInstance> instances = new ArrayList<>();
        for (ConnectorInstance instance : instanceRepository.findAll()) {
            if (connector.getId().equals(instance.getConnectorId())) {
                if (environment == null || environment.isBlank() || environment.trim().equalsIgnoreCase(instance.getEnvironment())) {
                    instances.add(instance);
                }
            }
        }
        if (instances.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND, "No connector instance configured for connector " + connector.getId());
        }
        if (instances.size() > 1) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "environment or instanceId is required for connector with multiple instances: " + connector.getId());
        }
        return instances.get(0);
    }

    private void record(TransactionScope scope, Connector connector, ConnectorInstance instance, String action, String reason) {
        String actor = actor();
        String traceId = TraceContext.getTraceId().orElse(null);
        String objectId = instance != null ? instance.getId() : connector.getId();
        if (auditBridge != null) {
            auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(), actor,
                "CONNECTOR_" + action.toUpperCase(), "CONNECTOR_LIFECYCLE", objectId, "SUCCESS", traceId,
                null, "reason=" + reason);
        }
        ConnectorOperationEvent event = new ConnectorOperationEvent();
        event.setTenantId(scope.getTenantId());
        event.setMaisonId(scope.getMaisonId());
        event.setConnectorId(connector.getId());
        event.setConnectorType(connector.getType());
        event.setAction(action);
        event.setStatus("COMPLETED");
        event.setSuccess(true);
        event.setMessage(reason);
        event.setActor(actor);
        event.setTraceId(traceId);
        event.setOperatedAt(LocalDateTime.now());
        operationEventRepository.save(event);
    }

    private Map<String, Object> result(Connector connector, ConnectorInstance instance, boolean enabled, boolean idempotent) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("connectorId", connector.getId());
        out.put("instanceId", instance.getId());
        out.put("environment", instance.getEnvironment());
        out.put("enabled", enabled);
        out.put("retired", Boolean.TRUE.equals(connector.getRetired()));
        out.put("idempotent", idempotent);
        out.put("operatedBy", actor());
        out.put("operatedAt", LocalDateTime.now().toString());
        return out;
    }

    private String actor() {
        String actor = IntegrationRequestContext.getActor();
        return actor == null || actor.isBlank() ? "system" : actor;
    }
}
