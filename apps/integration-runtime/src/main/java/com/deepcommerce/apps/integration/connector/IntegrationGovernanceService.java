package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.apps.integration.connector.spoke.SpokeGate;
import com.deepcommerce.apps.integration.connector.spoke.SpokeReadinessService;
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
import org.springframework.core.env.Environment;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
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
        "Simulated adapter status has not been verified by a live health probe";
    private static final String HEALTH_PROBE_MISSING = "No health probe recorded for this adapter";
    private static final String PAYMENT_READ_ONLY_REASON =
        "Managed by Payment Runtime; read-only in Integration landscape";
    private static final String GROUP_READ_ONLY_REASON =
        "Group workspace is read-only; switch to a Maison workspace to change OMS binding or query availability";
    private static final Set<String> CONNECTOR_TYPES = Set.of("oms", "payment", "logistics", "sap", "crm", "channel");
    private static final Set<String> SIMULATE_MODES = Set.of(
        "available", "out_of_stock", "stockout", "rejected", "timeout", "unavailable",
        "auth_error", "authentication_error", "config_error", "configuration_error",
        "unknown", "missing_field", "missing_fields");

    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;
    private final MaisonConnectorBindingRepository bindingRepository;
    private final SpokeGate spokeGate;
    private final Environment runtimeEnvironment;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    @Value("${ce.integration.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Value("${ce.integration.health-probe.enabled:false}")
    private boolean healthProbeEnabled;

    @Value("${ce.integration.config-apply.enabled:false}")
    private boolean configApplyEnabled;

    @Value("${ce.integration.lifecycle.enabled:false}")
    private boolean lifecycleEnabled;

    @Value("${ce.integration.default-environment:non-prod}")
    private String defaultEnvironment;

    @Value("${ce.integration.callback.verify.enabled:true}")
    private boolean callbackVerifyEnabled;

    @Value("${ce.integration.callback.secret:${CE_INTEGRATION_CALLBACK_SECRET:}}")
    private String callbackSecret;

    @Value("${ce.integration.callback.tenant.enforce:true}")
    private boolean callbackTenantEnforce;

    @Autowired(required = false)
    private SpokeReadinessService spokeReadinessService;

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

    @Autowired(required = false)
    private ConnectorHealthCheckRepository healthCheckRepository;

    @Autowired(required = false)
    private ConnectorOperationEventRepository operationEventRepository;

    @Autowired(required = false)
    private ConnectorHealthProbeService healthProbeService;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    private record SourceInfo(boolean simulated, String source) {
    }

    private record AuthorizationDecision(boolean authorized, String source, boolean applicable) {
    }

    public Map<String, Object> runtimeCapabilities() {
        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("probeEnabled", healthProbeEnabled);
        capabilities.put("simulatorAllowed", simulatorAllowed);
        capabilities.put("configApplyEnabled", configApplyEnabled);
        capabilities.put("lifecycleEnabled", lifecycleEnabled);
        capabilities.put("defaultEnvironment", defaultEnvironment);
        return capabilities;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> landscape() {
        return landscape(null, Map.of());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> landscape(String requestedEnvironment, Map<String, String> filters) {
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
        Map<String, List<ConnectorInstance>> instancesByConnector = new LinkedHashMap<>();
        List<ConnectorInstance> allInstances = instanceRepository.findAll();
        if (allInstances != null) {
            List<ConnectorInstance> sorted = new ArrayList<>(allInstances);
            sorted.sort(Comparator
                .comparing((ConnectorInstance i) -> i.getEnvironment() == null ? "" : i.getEnvironment())
                .thenComparing(i -> i.getId() == null ? "" : i.getId()));
            for (ConnectorInstance instance : sorted) {
                instancesByConnector.computeIfAbsent(instance.getConnectorId(), k -> new ArrayList<>()).add(instance);
            }
        }
        Map<String, ConnectorHealthCheck> latestInstanceCheck = latestLiveCheckByInstance();
        Map<String, ConnectorHealthCheck> latestConnectorCheck = latestLiveCheckByConnector();
        List<ConnectorOperationEvent> recentEvents = List.of();
        if (!groupWorkspace && operationEventRepository != null) {
            recentEvents = operationEventRepository
                .findTop100ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(tenantId, maisonId);
        }
        Map<String, ConnectorOperationEvent> latestEventByConnector = new LinkedHashMap<>();
        for (ConnectorOperationEvent event : recentEvents) {
            latestEventByConnector.putIfAbsent(event.getConnectorId(), event);
        }

        List<Map<String, Object>> views = new ArrayList<>();
        for (Connector connector : connectorRepository.findAllByOrderByTypeAscNameAsc()) {
            boolean isOms = OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType());
            boolean paymentOwned = isPaymentConnector(connector);
            MaisonConnectorBinding binding = bindingByType.get(connector.getType());
            boolean bound = binding != null && connector.getId().equals(binding.getConnectorId());
            List<ConnectorInstance> instances = instancesByConnector.getOrDefault(connector.getId(), List.of());
            ConnectorInstance instance = selectInstance(connector.getId(), binding, bound, instances, requestedEnvironment);
            boolean bindingInstanceMissing = bound && binding != null
                && binding.getInstanceId() != null && !binding.getInstanceId().isBlank()
                && instance == null;
            boolean instanceConfigured = instance != null;

            AuthorizationDecision authorization;
            if (isOms) {
                if (groupWorkspace) {
                    authorization = new AuthorizationDecision(false, "GROUP_READ_ONLY", false);
                } else if (bound) {
                    boolean ok = Boolean.TRUE.equals(binding.getAuthorized());
                    authorization = new AuthorizationDecision(ok, ok ? "BINDING" : "BINDING_UNAUTHORIZED", true);
                } else {
                    OmsConnectorAuthorization explicit = explicitAuthorizationByConnector.get(connector.getId());
                    if (explicit == null) {
                        authorization = new AuthorizationDecision(false, "NONE", true);
                    } else if (Boolean.TRUE.equals(explicit.getAuthorized())) {
                        authorization = new AuthorizationDecision(true,
                            firstNonBlank(explicit.getAuthorizationSource(), "ADMIN"), true);
                    } else {
                        authorization = new AuthorizationDecision(false, "DENIED", true);
                    }
                }
            } else {
                authorization = new AuthorizationDecision(true, "NOT_REQUIRED", false);
            }

            SourceInfo sourceInfo = resolveSource(connector, instance, isOms);
            String storedStatus = firstNonBlank(
                instance == null ? null : instance.getStatus(),
                connector.getStatus());
            boolean enabled = instance == null || !Boolean.FALSE.equals(instance.getEnabled());
            boolean retired = Boolean.TRUE.equals(connector.getRetired());
            boolean disabled = retired || !enabled || "disabled".equalsIgnoreCase(storedStatus);
            ConnectorHealthCheck latest = instance != null
                ? latestInstanceCheck.get(instance.getId())
                : latestConnectorCheck.get(connector.getId());
            boolean liveProbe = latest != null && "LIVE".equalsIgnoreCase(latest.getSource())
                && !sourceInfo.simulated() && !disabled;
            boolean probed = liveProbe;
            String healthSource;
            String effectiveStatus;
            String healthDetail;
            String lastCheckedAt = null;
            Integer responseTimeMs = null;
            String probeReason = null;
            if (retired) {
                healthSource = sourceInfo.simulated() ? "SIMULATED_UNPROBED" : "UNPROBED";
                effectiveStatus = "retired";
                healthDetail = "Adapter is retired (read-only archive)";
            } else if (disabled) {
                healthSource = sourceInfo.simulated() ? "SIMULATED_UNPROBED" : "UNPROBED";
                effectiveStatus = "disabled";
                healthDetail = !enabled ? "Adapter is disabled (lifecycle)" : "Adapter is disabled in configuration";
            } else if (probed) {
                healthSource = "PROBE";
                effectiveStatus = latest.getStatus() == null ? "unknown" : latest.getStatus();
                healthDetail = firstNonBlank(latest.getDetail(), latest.getReason());
                lastCheckedAt = latest.getCheckedAt() == null ? null : latest.getCheckedAt().toString();
                responseTimeMs = latest.getLatencyMs();
                probeReason = latest.getReason();
            } else {
                healthSource = sourceInfo.simulated() ? "SIMULATED_UNPROBED" : "UNPROBED";
                effectiveStatus = "unknown";
                healthDetail = sourceInfo.simulated() ? HEALTH_PROBE_MISSING_SIMULATED : HEALTH_PROBE_MISSING;
            }

            boolean readOnly = paymentOwned || groupWorkspace || retired;
            String readOnlyReason = paymentOwned
                ? PAYMENT_READ_ONLY_REASON
                : (groupWorkspace ? GROUP_READ_ONLY_REASON : (retired ? "Adapter is retired (read-only archive)" : null));
            String healthGate = resolveHealthGate(isOms, disabled, instanceConfigured, probed, effectiveStatus,
                bindingInstanceMissing);
            if (retired) {
                healthGate = "RETIRED";
            } else if (isOms && bound && !groupWorkspace) {
                healthGate = "NOT_APPLICABLE";
            }
            boolean requiresHealthAck = "UNPROBED_ACK_REQUIRED".equals(healthGate);
            boolean switchable = isOms && !paymentOwned && !groupWorkspace && authorization.authorized()
                && !bound && !disabled && !retired && enabled && instanceConfigured && !bindingInstanceMissing
                && ("HEALTHY".equals(healthGate) || "UNPROBED_ACK_REQUIRED".equals(healthGate));

            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", connector.getId());
            view.put("connectorId", connector.getId());
            view.put("name", connector.getName());
            view.put("type", connector.getType());
            view.put("status", effectiveStatus);
            view.put("storedStatus", storedStatus);
            view.put("enabled", enabled);
            view.put("retired", retired);
            view.put("lifecycleChangedAt", instance == null || instance.getLifecycleChangedAt() == null ? null : instance.getLifecycleChangedAt().toString());
            view.put("lifecycleChangedBy", instance == null ? null : instance.getLifecycleChangedBy());
            view.put("retiredAt", connector.getRetiredAt() == null ? null : connector.getRetiredAt().toString());
            view.put("retiredBy", connector.getRetiredBy());
            view.put("probed", probed);
            view.put("healthSource", healthSource);
            view.put("lastCheckedAt", lastCheckedAt);
            view.put("healthDetail", healthDetail);
            view.put("responseTimeMs", responseTimeMs);
            view.put("probeReason", probeReason);
            view.put("version", connector.getVersion());
            view.put("simulated", sourceInfo.simulated());
            view.put("source", sourceInfo.source());
            view.put("owner", connector.getOwner());
            view.put("description", connector.getDescription());
            view.put("authorized", authorization.authorized());
            view.put("authorizationSource", authorization.source());
            view.put("authorizationApplicable", authorization.applicable());
            view.put("bound", bound);
            view.put("readOnly", readOnly);
            view.put("readOnlyReason", readOnlyReason);
            view.put("scopeRestricted", groupWorkspace);
            view.put("switchable", switchable);
            view.put("healthGate", healthGate);
            view.put("requiresHealthAck", requiresHealthAck);
            view.put("instanceId", instance != null ? instance.getId()
                : (bound && binding != null ? binding.getInstanceId() : null));
            view.put("environment", instance == null ? null : instance.getEnvironment());
            view.put("instanceConfigured", instanceConfigured);
            view.put("instanceVersion", instance == null ? null : instance.getVersion());
            view.put("provider", instance != null && instance.getProvider() != null
                ? instance.getProvider() : defaultProvider(connector));
            view.put("mappingProfile", instance != null && instance.getMappingProfile() != null
                ? instance.getMappingProfile() : OmsProviderProfile.resolve(connector, instance).mappingVersion());
            view.put("authMode", instance != null && instance.getAuthMode() != null ? instance.getAuthMode() : "NONE");
            view.put("credentialConfigured", instance != null
                && (instance.getAuthMode() == null || "NONE".equalsIgnoreCase(instance.getAuthMode())
                    || (instance.getCredentialRef() != null && !instance.getCredentialRef().isBlank())));
            view.put("healthPath", instance != null && instance.getHealthPath() != null
                ? instance.getHealthPath() : "/health");
            view.put("endpoint", instance == null ? null : instance.getEndpoint());
            view.put("timeoutMs", instance == null ? null : instance.getTimeoutMs());
            view.put("configSource", instance != null ? instance.getConfigSource() : null);
            view.put("configVersion", instance != null ? instance.getConfigVersion() : null);

            Map<String, Object> last = null;
            if (!groupWorkspace) {
                ConnectorOperationEvent lastEvent = latestEventByConnector.get(connector.getId());
                if (lastEvent != null) {
                    last = new LinkedHashMap<>();
                    last.put("action", lastEvent.getAction());
                    last.put("timestamp", lastEvent.getOperatedAt() == null ? null : lastEvent.getOperatedAt().toString());
                    last.put("success", Boolean.TRUE.equals(lastEvent.getSuccess()));
                    last.put("operationStatus", lastEvent.getStatus());
                    last.put("availabilityStatus", lastEvent.getAvailabilityStatus());
                    last.put("message", lastEvent.getMessage());
                    last.put("actor", lastEvent.getActor());
                    last.put("traceId", lastEvent.getTraceId());
                } else if (bound && binding != null) {
                    last = new LinkedHashMap<>();
                    last.put("action", "binding");
                    last.put("timestamp", binding.getUpdatedAt() == null ? null : binding.getUpdatedAt().toString());
                    last.put("success", Boolean.TRUE.equals(binding.getAuthorized()));
                    last.put("operationStatus", Boolean.TRUE.equals(binding.getAuthorized()) ? "COMPLETED" : "FAILED");
                }
            }
            if (last != null) {
                view.put("lastOperation", last);
            }
            if (matchesFilters(view, filters)) {
                views.add(view);
            }
        }
        return views;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> landscapePage(String requestedEnvironment, Map<String, String> filters,
                                             int page, int size) {
        List<Map<String, Object>> all = landscape(requestedEnvironment, filters);
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, 200));
        int from = Math.min(safePage * safeSize, all.size());
        int to = Math.min(from + safeSize, all.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", new ArrayList<>(all.subList(from, to)));
        result.put("total", all.size());
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("hasNext", to < all.size());
        return result;
    }

    /**
     * Backward-compatible OMS effective view; delegates to the generic adapter effective view.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> effectiveOms() {
        return effectiveAdapter(OMS_CONNECTOR_TYPE);
    }

    /**
     * Effective adapter view for the current Maison. OMS returns the bound connector and its
     * interface catalog; other adapter types return active/enabled connectors plus their
     * truthful interface catalog. Group workspaces return an explicit empty effective state.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> effectiveAdapter(String rawType) {
        String type = rawType == null ? "" : rawType.trim().toLowerCase(Locale.ROOT);
        if (!CONNECTOR_TYPES.contains(type)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported adapter type: " + rawType);
        }
        TransactionScope scope = TransactionScopeContext.require();
        String tenantId = scope.getTenantId();
        String maisonId = firstNonBlank(scope.getMaisonId(), tenantId);
        boolean groupWorkspace = isGroupScope(scope);
        boolean callbackSecretConfigured = callbackSecret != null && !callbackSecret.isBlank();
        boolean isOms = OMS_CONNECTOR_TYPE.equals(type);

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("simulatorAllowed", simulatorAllowed);
        flags.put("healthProbeEnabled", healthProbeEnabled);
        flags.put("configApplyEnabled", configApplyEnabled);
        flags.put("lifecycleEnabled", lifecycleEnabled);
        flags.put("callbackVerifyEnabled", callbackVerifyEnabled);
        flags.put("callbackSecretConfigured", callbackSecretConfigured);
        flags.put("callbackTenantEnforce", callbackTenantEnforce);

        SpokeReadinessService.SpokeSettings spokeSettings = null;
        if (spokeReadinessService != null && isOms) {
            spokeSettings = spokeReadinessService.settings("oms");
        }
        Map<String, Object> spoke = new LinkedHashMap<>();
        spoke.put("mode", spokeSettings == null ? "unknown" : spokeSettings.mode());
        spoke.put("failClosed", spokeSettings != null && spokeSettings.failClosed());
        spoke.put("endpointConfigured", spokeSettings != null && spokeSettings.endpointConfigured());
        spoke.put("credentialConfigured", spokeSettings != null && spokeSettings.credentialConfigured());
        spoke.put("transportWired", spokeSettings != null && spokeSettings.transportWired());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", type);
        out.put("tenantId", tenantId);
        out.put("maisonId", maisonId);
        out.put("groupReadOnly", groupWorkspace);
        out.put("flags", flags);
        out.put("spoke", spoke);
        if (groupWorkspace) {
            out.put("bound", false);
            out.put("connector", null);
            out.put("highlightedConnectorIds", List.of());
            out.put("bindingUpdatedAt", null);
            out.put("lastSwitch", null);
            List<Map<String, Object>> noInterfaces = List.of();
            out.put("interfaces", noInterfaces);
            out.put("counts", interfaceCounts(noInterfaces));
            return out;
        }

        List<Map<String, Object>> rows = landscape(null, Map.of());
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, type)
            .orElse(null);
        Map<String, Object> connectorView = null;
        List<String> highlightedConnectorIds = new ArrayList<>();
        if (binding != null) {
            for (Map<String, Object> row : rows) {
                if (type.equalsIgnoreCase(String.valueOf(row.get("type")))
                        && Boolean.TRUE.equals(row.get("bound"))
                        && binding.getConnectorId() != null
                        && binding.getConnectorId().equals(String.valueOf(row.get("connectorId")))) {
                    connectorView = row;
                    highlightedConnectorIds.add(String.valueOf(row.get("connectorId")));
                    break;
                }
            }
            if (connectorView == null && !isOms) {
                for (Map<String, Object> row : rows) {
                    if (type.equalsIgnoreCase(String.valueOf(row.get("type")))
                            && binding.getConnectorId() != null
                            && binding.getConnectorId().equals(String.valueOf(row.get("connectorId")))) {
                        connectorView = row;
                        highlightedConnectorIds.add(String.valueOf(row.get("connectorId")));
                        break;
                    }
                }
            }
        }
        if (!isOms && highlightedConnectorIds.isEmpty()) {
            for (Map<String, Object> row : rows) {
                if (type.equalsIgnoreCase(String.valueOf(row.get("type")))
                        && isActiveConnectorRow(row)) {
                    highlightedConnectorIds.add(String.valueOf(row.get("connectorId")));
                }
            }
        }
        Map<String, Object> lastSwitch = null;
        if (isOms && switchHistoryRepository != null) {
            List<OmsSwitchHistory> recent = switchHistoryRepository
                .findTop20ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(tenantId, maisonId);
            if (recent != null && !recent.isEmpty()) {
                lastSwitch = historyRow(recent.get(0));
            }
        }
        List<Map<String, Object>> interfaces;
        if (isOms) {
            interfaces = connectorView == null
                ? List.of()
                : buildEffectiveOmsInterfaces(connectorView, spokeSettings, callbackSecretConfigured);
        } else {
            boolean operable = !highlightedConnectorIds.isEmpty();
            interfaces = switch (type) {
                case "payment" -> buildPaymentInterfaces();
                case "channel" -> buildChannelInterfaces(operable);
                case "logistics" -> buildLogisticsInterfaces(operable);
                case "sap" -> buildSapInterfaces(operable);
                case "crm" -> buildCrmInterfaces(operable);
                default -> List.of();
            };
        }

        out.put("bound", connectorView != null);
        out.put("connector", connectorView);
        out.put("highlightedConnectorIds", highlightedConnectorIds);
        out.put("bindingUpdatedAt", binding != null && binding.getUpdatedAt() != null
            ? binding.getUpdatedAt().toString() : null);
        out.put("lastSwitch", lastSwitch);
        out.put("interfaces", interfaces);
        out.put("counts", interfaceCounts(interfaces));
        return out;
    }

    /**
     * Canonical adapter interface catalog for Developer Center documentation. Independent of
     * the current Maison binding; includes every defined adapter interface grouped by adapterType.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> adapterInterfaceCatalog() {
        List<Map<String, Object>> all = new ArrayList<>();
        Map<String, Object> omsView = new LinkedHashMap<>();
        omsView.put("connectorId", "oms-baison");
        omsView.put("provider", "BAISON");
        omsView.put("mappingProfile", "BAISON_V1");
        omsView.put("simulated", true);
        omsView.put("status", "unknown");
        omsView.put("retired", false);
        omsView.put("enabled", true);
        omsView.put("authMode", "NONE");
        omsView.put("credentialConfigured", true);
        omsView.put("healthPath", "/health");
        boolean callbackSecretConfigured = callbackSecret != null && !callbackSecret.isBlank();
        appendAdapterCatalog(all, "oms",
            buildEffectiveOmsInterfaces(omsView, null, callbackSecretConfigured));
        appendAdapterCatalog(all, "payment", buildPaymentInterfaces());
        appendAdapterCatalog(all, "channel", buildChannelInterfaces(true));
        appendAdapterCatalog(all, "logistics", buildLogisticsInterfaces(true));
        appendAdapterCatalog(all, "sap", buildSapInterfaces(true));
        appendAdapterCatalog(all, "crm", buildCrmInterfaces(true));
        return all;
    }

    private static void appendAdapterCatalog(List<Map<String, Object>> out, String adapterType,
                                             List<Map<String, Object>> interfaces) {
        for (Map<String, Object> row : interfaces) {
            Map<String, Object> copy = new LinkedHashMap<>(row);
            copy.put("adapterType", adapterType);
            out.add(copy);
        }
    }

    private static boolean isActiveConnectorRow(Map<String, Object> row) {
        String status = String.valueOf(row.get("status") == null ? "" : row.get("status"));
        return !"disabled".equalsIgnoreCase(status)
            && !"retired".equalsIgnoreCase(status)
            && !Boolean.TRUE.equals(row.get("retired"))
            && !Boolean.FALSE.equals(row.get("enabled"));
    }

    private List<Map<String, Object>> buildPaymentInterfaces() {
        List<Map<String, Object>> interfaces = new ArrayList<>();
        interfaces.add(interfaceRow("payment-attempt", "active", "CE_TO_EXTERNAL",
            "POST /api/v1/payment-intents/{intentNo}/attempts",
            "Payment Runtime -> PSP payment attempt",
            "HTTP/JSON", "Payment Runtime (PSP credentials)", "EXTERNAL_OWNED"));
        interfaces.add(interfaceRow("payment-query", "active", "CE_TO_EXTERNAL",
            "POST /api/v1/payment-intents/{intentNo}/query",
            "Payment Runtime -> PSP result query",
            "HTTP/JSON", "Payment Runtime (PSP credentials)", "EXTERNAL_OWNED"));
        interfaces.add(interfaceRow("payment-refund-query", "active", "CE_TO_EXTERNAL",
            "POST /api/v1/refunds/{refundNo}/query",
            "Payment Runtime -> PSP refund query",
            "HTTP/JSON", "Payment Runtime (PSP credentials)", "EXTERNAL_OWNED"));
        interfaces.add(interfaceRow("psp-callback", "push", "EXTERNAL_TO_CE",
            "POST /api/v1/payments/{provider}/callback",
            "callback receipt + payment state transition",
            "HTTP callback", "WeChat Pay v3 / Alipay RSA2 signature", "EXTERNAL_OWNED"));
        return interfaces;
    }

    private List<Map<String, Object>> buildChannelInterfaces(boolean operable) {
        String state = operable ? "CAPABILITY_ONLY" : "INACTIVE";
        List<Map<String, Object>> interfaces = new ArrayList<>();
        interfaces.add(interfaceRow("channel-order-handoff", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.handoff (TmallAdapter)", "POST /router/rest",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-order-cancel", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.cancel (TmallAdapter)", "POST /router/rest (taobao.trade.close)",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-order-status", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.queryStatus (TmallAdapter)", "GET /router/rest (taobao.trade.fullinfo.get)",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-allocate", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.allocate (TmallAdapter)", "POST /router/rest (taobao.wlb.order.consign)",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-ship", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.ship (TmallAdapter)", "POST /router/rest (taobao.logistics.online.send)",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-refund-query", "active", "CE_TO_EXTERNAL",
            "OmsAdapter.returnOrder (TmallAdapter)", "POST /router/rest (taobao.refund.get)",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("channel-bqhub-contract", "push", "EXTERNAL_TO_CE",
            "contracts/integrations/tmall-bqhub.yaml", "Tmall BQ Hub order/inventory/refund sync",
            "Contract skeleton", "TBD", "CONTRACT_ONLY"));
        return interfaces;
    }

    private List<Map<String, Object>> buildLogisticsInterfaces(boolean operable) {
        String state = operable ? "CAPABILITY_ONLY" : "INACTIVE";
        List<Map<String, Object>> interfaces = new ArrayList<>();
        interfaces.add(interfaceRow("logi-waybill-create", "active", "CE_TO_EXTERNAL",
            "POST /api/v1/adapters/logi/{provider}/waybill", "POST /api/waybill/create",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("logi-tracking-query", "active", "CE_TO_EXTERNAL",
            "LogiAdapter.queryTracking", "GET /api/waybill/query",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("logi-waybill-cancel", "active", "CE_TO_EXTERNAL",
            "LogiAdapter.cancelWaybill", "POST /api/waybill/cancel",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("logi-route-callback", "push", "EXTERNAL_TO_CE",
            "POST /callbacks/sf/route", "message_audit (IN)",
            "HTTP webhook", "X-SF-Sign (verify TODO)", "NOT_WIRED"));
        interfaces.add(interfaceRow("logi-delivered-event", "push", "EXTERNAL_TO_CE",
            "logistics.delivered", "com.deepcommerce.logistics.delivered",
            "CloudEvents / RabbitMQ", "Event contract", "CONTRACT_ONLY"));
        return interfaces;
    }

    private List<Map<String, Object>> buildSapInterfaces(boolean operable) {
        String state = operable ? "CAPABILITY_ONLY" : "INACTIVE";
        List<Map<String, Object>> interfaces = new ArrayList<>();
        interfaces.add(interfaceRow("sap-master-sales-context", "local", "LOCAL",
            "GET /api/v1/integrations/master-data/sales-context", "master_data_projections",
            "Local projection", "Session scope", "LOCAL"));
        interfaces.add(interfaceRow("sap-master-domain", "local", "LOCAL",
            "GET /api/v1/integrations/master-data/{domain}", "master_data_projections",
            "Local projection", "Session scope", "LOCAL"));
        interfaces.add(interfaceRow("sap-master-status", "local", "LOCAL",
            "GET /api/v1/integrations/master-data/status", "master_data_projections",
            "Local projection", "Session scope", "LOCAL"));
        interfaces.add(interfaceRow("sap-po-create", "active", "CE_TO_EXTERNAL",
            "SapPoAdapter.createPo", "POST /api/po/create",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("sap-po-query", "active", "CE_TO_EXTERNAL",
            "SapPoAdapter.queryPo", "GET /api/po/query",
            "HTTP/JSON", "Adapter auth", state));
        interfaces.add(interfaceRow("sap-master-sync-event", "push", "EXTERNAL_TO_CE",
            "store.updated", "com.deepcommerce.store.updated",
            "CloudEvents / RabbitMQ", "Event contract", "CONTRACT_ONLY"));
        return interfaces;
    }

    private List<Map<String, Object>> buildCrmInterfaces(boolean operable) {
        String state = operable ? "LEGACY_COMPAT" : "INACTIVE";
        List<Map<String, Object>> interfaces = new ArrayList<>();
        interfaces.add(interfaceRow("crm-contact-sync", "active", "CE_TO_EXTERNAL",
            "POST /admin/api/v1/crm/{vendor}/sync-contact",
            "POST /rest/contacts/{customerId}",
            "HTTP/JSON", "ic:adapter:config", state));
        interfaces.add(interfaceRow("crm-tags-add", "active", "CE_TO_EXTERNAL",
            "POST /admin/api/v1/crm/{vendor}/contacts/{customerId}/tags",
            "POST /rest/contacts/{customerId}/tags",
            "HTTP/JSON", "ic:adapter:config", state));
        interfaces.add(interfaceRow("crm-tags-query", "active", "CE_TO_EXTERNAL",
            "GET /admin/api/v1/crm/{vendor}/contacts/{customerId}/tags",
            "GET /rest/contacts/{customerId}/tags",
            "HTTP/JSON", "ic:adapter:view", state));
        interfaces.add(interfaceRow("crm-campaign-send", "active", "CE_TO_EXTERNAL",
            "POST /admin/api/v1/crm/{vendor}/campaigns/{campaignId}/send",
            "POST /rest/campaigns/{campaignId}/send",
            "HTTP/JSON", "ic:adapter:config", state));
        interfaces.add(interfaceRow("crm-track-event", "active", "CE_TO_EXTERNAL",
            "POST /admin/api/v1/crm/{vendor}/track-event",
            "POST /rest/events",
            "HTTP/JSON", "ic:adapter:config", state));
        interfaces.add(interfaceRow("crm-webhook", "push", "EXTERNAL_TO_CE",
            "POST /admin/api/v1/crm/webhook/{vendor}",
            "crm_sync_records (CRM_TO_CE)",
            "HTTP webhook", "ic:adapter:config (no signature verification)", state));
        interfaces.add(interfaceRow("crm-sync-records", "local", "LOCAL",
            "GET /admin/api/v1/crm/{vendor}/sync-records",
            "crm_sync_records",
            "Local projection", "ic:adapter:view", "LOCAL"));
        return interfaces;
    }

    private List<Map<String, Object>> buildEffectiveOmsInterfaces(Map<String, Object> view,
                                                                  SpokeReadinessService.SpokeSettings spoke,
                                                                  boolean callbackSecretConfigured) {
        String connectorId = valueOrNull(view.get("connectorId"));
        String providerRaw = valueOrNull(view.get("provider"));
        String mappingRaw = valueOrNull(view.get("mappingProfile"));
        OmsProviderProfile profile = OmsProviderProfile.fromCode(providerRaw);
        if (profile == null) profile = OmsProviderProfile.fromCode(mappingRaw);
        if (profile == null) profile = OmsProviderProfile.resolveById(connectorId);

        boolean simulated = Boolean.TRUE.equals(view.get("simulated"));
        String status = String.valueOf(view.get("status") == null ? "" : view.get("status"));
        boolean operable = !"disabled".equalsIgnoreCase(status)
            && !"retired".equalsIgnoreCase(status)
            && !Boolean.TRUE.equals(view.get("retired"))
            && !Boolean.FALSE.equals(view.get("enabled"));
        boolean failClosed = spoke != null && spoke.failClosed();
        String authMode = firstNonBlank(valueOrNull(view.get("authMode")), "NONE");
        boolean credentialMissing = !"NONE".equalsIgnoreCase(authMode)
            && !Boolean.TRUE.equals(view.get("credentialConfigured"));
        String auth = credentialMissing ? authMode + " (credential missing)" : authMode;
        String healthPath = firstNonBlank(valueOrNull(view.get("healthPath")), "/health");

        List<Map<String, Object>> interfaces = new ArrayList<>();
        String availabilityState;
        if (!operable) availabilityState = "INACTIVE";
        else if (simulated) availabilityState = simulatorAllowed ? "SIMULATED" : "FLAG_DISABLED";
        else if (failClosed) availabilityState = "FAIL_CLOSED";
        else availabilityState = "ACTIVE";
        interfaces.add(interfaceRow(
            "availability", "passthrough", "CE_TO_OMS",
            "POST /api/v1/inventory/availability",
            "POST " + profile.inventoryPath(),
            "HTTP/JSON", auth, availabilityState));

        // Fapiao (invoice) service is designed to pass through to OMS; the transport is not wired yet.
        interfaces.add(interfaceRow(
            "fapiao-passthrough", "passthrough", "CE_TO_OMS",
            "POST /api/v1/fapiao",
            "OMS fapiao passthrough endpoint",
            "HTTP/JSON", auth, "NOT_WIRED"));

        String probeState;
        if (!operable) probeState = "INACTIVE";
        else if (!healthProbeEnabled) probeState = "FLAG_DISABLED";
        else if (failClosed) probeState = "FAIL_CLOSED";
        else if (simulated) probeState = "SIMULATED";
        else probeState = "ACTIVE";
        interfaces.add(interfaceRow(
            "health-probe", "active", "CE_TO_OMS",
            "POST /api/v1/integrations/connectors/{connectorId}/probe",
            "GET " + healthPath,
            "HTTP", auth, probeState));

        String legacyState = operable ? "LEGACY_COMPAT" : "INACTIVE";
        interfaces.add(interfaceRow(
            "order-handoff", "active", "CE_TO_OMS",
            "POST /admin/api/v1/adapters/{vendor}/handoff",
            "POST /orders/handoff",
            "HTTP/JSON", "Legacy adapter auth", legacyState));
        interfaces.add(interfaceRow(
            "order-cancel", "active", "CE_TO_OMS",
            "POST /admin/api/v1/adapters/{vendor}/cancel",
            "POST /orders/cancel",
            "HTTP/JSON", "Legacy adapter auth", legacyState));

        boolean baisonProvider = profile == OmsProviderProfile.BAISON;
        String callbackState;
        if (!baisonProvider) {
            callbackState = "NOT_WIRED";
        } else if (callbackVerifyEnabled && !callbackSecretConfigured) {
            callbackState = "FAIL_CLOSED";
        } else {
            callbackState = "ACTIVE";
        }
        String callbackAuth;
        if (!baisonProvider) {
            callbackAuth = "Baison only";
        } else if (!callbackVerifyEnabled) {
            callbackAuth = "Signature verification disabled";
        } else if (!callbackSecretConfigured) {
            callbackAuth = "HMAC-SHA256 missing secret";
        } else {
            callbackAuth = callbackTenantEnforce
                ? "HMAC-SHA256 + tenant header"
                : "HMAC-SHA256";
        }
        interfaces.add(interfaceRow(
            "push-baison-status", "push", "OMS_TO_CE",
            "POST /callbacks/baison/status",
            "Outbox -> integration.baison.oms.order.status.updated",
            "HTTP webhook", callbackAuth, callbackState));

        interfaces.add(interfaceRow(
            "push-handoff-accepted", "push", "OMS_TO_CE",
            "oms.handoff.accepted",
            "com.deepcommerce.oms.handoff.accepted",
            "CloudEvents / RabbitMQ", "Contract frozen-v0.1", "CONTRACT_ONLY"));
        interfaces.add(interfaceRow(
            "push-oms-allocated", "push", "OMS_TO_CE",
            "oms.allocated",
            "com.deepcommerce.oms.allocated",
            "CloudEvents / RabbitMQ", "Event contract", "CONTRACT_ONLY"));
        interfaces.add(interfaceRow(
            "push-oms-shipped", "push", "OMS_TO_CE",
            "oms.shipped",
            "com.deepcommerce.oms.shipped",
            "CloudEvents / RabbitMQ", "Event contract", "CONTRACT_ONLY"));

        interfaces.add(interfaceRow(
            "sellable-projection", "local", "LOCAL",
            "GET /api/v1/inventory/sellable",
            "inventory_sellable_projections",
            "Local projection", "Session scope",
            operable ? "LOCAL" : "INACTIVE"));

        // The platform keeps a read-only invoice query page over local fapiao records; it never calls OMS.
        interfaces.add(interfaceRow(
            "fapiao-query", "local", "LOCAL",
            "GET /admin/api/v1/fapiao",
            "fapiaos (platform read-only query page)",
            "Local query", "Session scope", "CONTRACT_ONLY"));
        return interfaces;
    }

    private static Map<String, Object> interfaceRow(String id, String category, String direction,
                                                    String entry, String target, String protocol,
                                                    String auth, String state) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("category", category);
        row.put("direction", direction);
        row.put("entry", entry);
        row.put("target", target);
        row.put("protocol", protocol);
        row.put("auth", auth);
        row.put("state", state);
        return row;
    }

    private static Map<String, Object> interfaceCounts(List<Map<String, Object>> interfaces) {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("total", interfaces.size());
        for (String category : List.of("active", "passthrough", "push", "local")) {
            int count = 0;
            for (Map<String, Object> row : interfaces) {
                if (category.equals(row.get("category"))) count++;
            }
            counts.put(category, count);
        }
        return counts;
    }

    private static String valueOrNull(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * Runs an explicit live health probe. Simulated connectors return SIMULATED_UNPROBED and are
     * never persisted as healthy. Feature-flagged off by default (CE_INTEGRATION_HEALTH_PROBE_ENABLED).
     */
    @Transactional
    public Map<String, Object> probeConnector(String connectorId, String instanceId, String environment) {
        spokeGate.requireLive("oms");
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "probe connector health");
        if (!healthProbeEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Health probing is disabled in this environment (ce.integration.health-probe.enabled=false)");
        }
        if (healthProbeService == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Health probe service is unavailable");
        }
        if (connectorId == null || connectorId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "connectorId is required");
        }
        Connector connector = connectorRepository.findById(connectorId.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Adapter not found: " + connectorId));
        ConnectorInstance instance = resolveProbeInstance(connector.getId(), instanceId, environment);
        if (instance == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "No adapter instance configured for adapter " + connector.getId()
                    + (environment == null || environment.isBlank() ? "" : " in environment " + environment));
        }
        Map<String, Object> result = healthProbeService.probe(connector, instance);
        boolean skipped = Boolean.TRUE.equals(result.get("skipped"));
        boolean healthy = "healthy".equalsIgnoreCase(String.valueOf(result.get("status")));
        String operationStatus = skipped ? "SKIPPED" : (healthy ? "COMPLETED" : "FAILED");
        recordOperation(scope, scope.getTenantId(), scope.getMaisonId(), connector.getId(), connector.getType(),
            "probe", operationStatus, null, skipped || healthy,
            firstNonBlank(String.valueOf(result.get("healthDetail")), String.valueOf(result.get("reason"))),
            IntegrationRequestContext.getActor(), null);
        if (!skipped && !healthy && auditBridge != null) {
            auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                IntegrationRequestContext.getActor(), "CONNECTOR_PROBE", "CONNECTOR", connector.getId(), "FAIL",
                TraceContext.getTraceId().orElse(null), null, String.valueOf(result.get("healthDetail")));
        }
        return result;
    }

    public Map<String, Object> probeAll(String environment) {
        spokeGate.requireLive("oms");
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "probe connectors");
        if (!healthProbeEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Health probing is disabled in this environment (ce.integration.health-probe.enabled=false)");
        }
        List<Map<String, Object>> results = new ArrayList<>();
        int healthy = 0;
        int unhealthy = 0;
        int skipped = 0;
        for (Connector connector : connectorRepository.findAllByOrderByTypeAscNameAsc()) {
            ConnectorInstance instance = resolveProbeInstance(connector.getId(), null, environment);
            if (instance == null) continue;
            Map<String, Object> result = probeConnector(connector.getId(), instance.getId(), environment);
            results.add(result);
            if (Boolean.TRUE.equals(result.get("skipped"))) skipped++;
            else if ("healthy".equalsIgnoreCase(String.valueOf(result.get("status")))) healthy++;
            else unhealthy++;
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", results.size());
        summary.put("healthy", healthy);
        summary.put("unhealthy", unhealthy);
        summary.put("skipped", skipped);
        summary.put("results", results);
        return summary;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recentHealthChecks(String connectorId, Integer limit) {
        TransactionScopeContext.require();
        if (healthProbeService == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Health probe service is unavailable");
        }
        return healthProbeService.recentChecks(connectorId, limit);
    }

    /**
     * Backward-compatible entry point; a reason is mandatory for auditability so callers
     * using this overload are rejected unless they provide the reason-aware overload.
     */
    @Transactional
    public Map<String, Object> switchOms(String connectorId) {
        return switchOms(connectorId, null, IntegrationRequestContext.getActor(), null, null, false);
    }

    @Transactional
    public Map<String, Object> switchOms(String connectorId, String reason, String actor) {
        return switchOms(connectorId, reason, actor, null, null, false);
    }

    @Transactional
    public Map<String, Object> switchOms(String connectorId, String reason, String actor,
                                         String instanceId, String environment, boolean acknowledgeUnprobed) {
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            runtimeEnvironment, "ADAPTER_SWITCH", "ADAPTER", connectorId, null);
        spokeGate.requireLive("oms");
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "switch the OMS binding");
        String tenantId = scope.getTenantId();
        String maisonId = scope.getMaisonId().trim();
        String trimmedReason = reason == null ? null : reason.trim();
        String effectiveActor = firstNonBlank(actor, IntegrationRequestContext.getActor(), "system");
        if (connectorId == null || connectorId.isBlank()) {
            throw rejectSwitch(scope, null, trimmedReason, effectiveActor,
                "connectorId is required", DcErrorCode.INVALID_REQUEST);
        }
        if (trimmedReason == null || trimmedReason.isBlank()) {
            throw rejectSwitch(scope, connectorId, trimmedReason, effectiveActor,
                "reason is required for OMS switch", DcErrorCode.INVALID_REQUEST);
        }
        if (trimmedReason.length() > 512) {
            throw rejectSwitch(scope, connectorId, trimmedReason, effectiveActor,
                "reason must be 512 characters or fewer", DcErrorCode.INVALID_REQUEST);
        }
        String targetConnectorId = connectorId.trim();
        Connector connector = connectorRepository.findById(targetConnectorId)
            .orElseThrow(() -> rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "Adapter not found: " + targetConnectorId, DcErrorCode.NOT_FOUND));
        if (isPaymentConnector(connector)) {
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                PAYMENT_READ_ONLY_REASON, DcErrorCode.FORBIDDEN);
        }
        if (!OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType())) {
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "Only OMS adapter binding can be switched here", DcErrorCode.INVALID_REQUEST);
        }
        if ("disabled".equalsIgnoreCase(connector.getStatus())) {
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "Adapter is disabled: " + connector.getStatus(), DcErrorCode.INVALID_REQUEST);
        }
        ConnectorInstance targetInstance = resolveTargetInstance(targetConnectorId, instanceId, environment);
        if (targetInstance == null) {
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "No target instance configured for adapter " + targetConnectorId, DcErrorCode.INVALID_REQUEST);
        }
        if ("disabled".equalsIgnoreCase(targetInstance.getStatus())) {
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "Adapter instance is disabled: " + targetInstance.getStatus(), DcErrorCode.INVALID_REQUEST);
        }

        // A target OMS binding must never steal a connector actively bound to another Maison.
        List<MaisonConnectorBinding> targetBindings =
            bindingRepository.findByConnectorTypeAndConnectorId(OMS_CONNECTOR_TYPE, targetConnectorId);
        if (targetBindings != null) {
            for (MaisonConnectorBinding existing : targetBindings) {
                if (existing == null) continue;
                boolean sameScope = tenantId.equals(existing.getTenantId()) && maisonId.equals(existing.getMaisonId());
                if (!sameScope) {
                    throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                        "Target OMS adapter is already bound to another Maison", DcErrorCode.FORBIDDEN);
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
                throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                    "Bound OMS adapter is not authorized for this Maison", DcErrorCode.FORBIDDEN);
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
            throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                "Target OMS adapter is not authorized for this Maison", DcErrorCode.FORBIDDEN);
        }

        // Health gate: only a LIVE healthy probe passes without explicit acknowledgement.
        ConnectorHealthCheck latest = latestCheckFor(targetConnectorId, targetInstance.getId());
        boolean simulated = resolveSource(connector, targetInstance, true).simulated();
        boolean liveHealthy = latest != null && "LIVE".equalsIgnoreCase(latest.getSource())
            && "healthy".equalsIgnoreCase(latest.getStatus()) && !simulated;
        if (!liveHealthy) {
            String healthMessage;
            if (latest != null && "LIVE".equalsIgnoreCase(latest.getSource()) && !simulated
                    && !"healthy".equalsIgnoreCase(latest.getStatus())) {
                healthMessage = "Target OMS adapter health probe is unhealthy: "
                    + firstNonBlank(latest.getReason(), latest.getDetail(), latest.getStatus());
                throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                    healthMessage, DcErrorCode.INVALID_REQUEST);
            }
            if (!acknowledgeUnprobed) {
                throw rejectSwitch(scope, targetConnectorId, trimmedReason, effectiveActor,
                    "Target OMS adapter health has not been verified by a live probe; "
                        + "explicit acknowledgeUnprobed is required", DcErrorCode.INVALID_REQUEST);
            }
        }

        MaisonConnectorBinding binding = current == null ? new MaisonConnectorBinding() : current;
        binding.setTenantId(tenantId);
        binding.setMaisonId(maisonId);
        binding.setConnectorType(OMS_CONNECTOR_TYPE);
        binding.setConnectorId(targetConnectorId);
        binding.setInstanceId(targetInstance.getId());
        binding.setAuthorized(true);
        binding.setUpdatedAt(now);
        bindingRepository.save(binding);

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
        recordOperation(scope, tenantId, maisonId, targetConnectorId, OMS_CONNECTOR_TYPE,
            "switch", "COMPLETED", null, true, trimmedReason, effectiveActor, fromConnectorId);
        if (auditBridge != null) {
            auditBridge.record(tenantId, IntegrationRequestContext.getWorkspaceId(), effectiveActor,
                "OMS_SWITCH", "CONNECTOR_BINDING",
                targetConnectorId, "SUCCESS", traceId, fromConnectorId,
                "to=" + targetConnectorId + ";instance=" + targetInstance.getId() + ";reason=" + trimmedReason);
        }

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
            history.add(historyRow(entry));
        }
        return history;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> omsSwitchHistoryPage(Map<String, String> filters, int page, int size) {
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "read OMS switch history");
        if (switchHistoryRepository == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("items", List.of());
            empty.put("total", 0);
            empty.put("page", 0);
            empty.put("size", Math.max(1, Math.min(size, 100)));
            empty.put("hasNext", false);
            return empty;
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Specification<OmsSwitchHistory> spec = historySpec(scope.getTenantId(), scope.getMaisonId().trim(), filters);
        Page<OmsSwitchHistory> result = switchHistoryRepository.findAll(spec,
            PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "operatedAt", "id")));
        List<Map<String, Object>> items = new ArrayList<>();
        for (OmsSwitchHistory row : result.getContent()) {
            items.add(historyRow(row));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", result.getTotalElements());
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("hasNext", result.hasNext());
        return out;
    }

    @Transactional(readOnly = true)
    public String exportOmsSwitchHistory(Map<String, String> filters) {
        TransactionScope scope = TransactionScopeContext.require();
        requireMaisonScope(scope, "export OMS switch history");
        if (switchHistoryRepository == null) {
            return "id,operatedAt,fromConnectorId,toConnectorId,reason,operatedBy,traceId,idempotent\n";
        }
        Specification<OmsSwitchHistory> spec = historySpec(scope.getTenantId(), scope.getMaisonId().trim(), filters);
        List<OmsSwitchHistory> rows = switchHistoryRepository.findAll(spec,
            PageRequest.of(0, 1000, Sort.by(Sort.Direction.DESC, "operatedAt", "id"))).getContent();
        StringBuilder csv = new StringBuilder("id,operatedAt,fromConnectorId,toConnectorId,reason,operatedBy,traceId,idempotent\n");
        for (OmsSwitchHistory row : rows) {
            csv.append(csvCell(row.getId())).append(',')
                .append(csvCell(row.getOperatedAt())).append(',')
                .append(csvCell(row.getFromConnectorId())).append(',')
                .append(csvCell(row.getToConnectorId())).append(',')
                .append(csvCell(row.getReason())).append(',')
                .append(csvCell(row.getOperatedBy())).append(',')
                .append(csvCell(row.getTraceId())).append(',')
                .append(csvCell(Boolean.TRUE.equals(row.getIdempotent()))).append('\n');
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> operations(String connectorId, String action, Integer limit) {
        TransactionScope scope = TransactionScopeContext.require();
        if (isGroupScope(scope) || operationEventRepository == null) {
            return List.of();
        }
        String maisonId = firstNonBlank(scope.getMaisonId(), scope.getTenantId());
        int safeLimit = limit == null ? 20 : Math.max(1, Math.min(limit, 100));
        List<Map<String, Object>> out = new ArrayList<>();
        for (ConnectorOperationEvent event : operationEventRepository
                .findTop100ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc(scope.getTenantId(), maisonId)) {
            if (connectorId != null && !connectorId.isBlank()
                    && !connectorId.trim().equals(event.getConnectorId())) {
                continue;
            }
            if (action != null && !action.isBlank() && !action.trim().equalsIgnoreCase(event.getAction())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", event.getId());
            row.put("connectorId", event.getConnectorId());
            row.put("connectorType", event.getConnectorType());
            row.put("action", event.getAction());
            row.put("status", event.getStatus());
            row.put("availabilityStatus", event.getAvailabilityStatus());
            row.put("success", Boolean.TRUE.equals(event.getSuccess()));
            row.put("message", event.getMessage());
            row.put("relatedConnectorId", event.getRelatedConnectorId());
            row.put("actor", event.getActor());
            row.put("traceId", event.getTraceId());
            row.put("operatedAt", event.getOperatedAt() == null ? null : event.getOperatedAt().toString());
            out.add(row);
            if (out.size() >= safeLimit) break;
        }
        return out;
    }

    /**
     * Remote OMS call is intentionally outside any database transaction; only the short
     * projection/operation write is transactional inside the projection service.
     */
    public Map<String, Object> queryAvailability(Map<String, Object> request) {
        spokeGate.requireLive("oms");
        TransactionScope scope = TransactionScopeContext.require();
        if (isGroupScope(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot query commercial sellable inventory; switch to a Maison workspace");
        }
        String tenantId = scope.getTenantId();
        String maisonId = firstNonBlank(scope.getMaisonId(), tenantId);
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "request body is required");
        }
        String sku = request.get("sku") == null ? null : String.valueOf(request.get("sku")).trim();
        if (sku == null || sku.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        String simulate = request.get("simulateResult") == null ? null : String.valueOf(request.get("simulateResult")).trim();
        if (simulate != null && !simulate.isBlank()) {
            if (!simulatorAllowed) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Simulator is disabled in this environment");
            }
            if (!SIMULATE_MODES.contains(simulate.toLowerCase(Locale.ROOT))) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Unsupported simulateResult: " + simulate + ". Allowed: " + SIMULATE_MODES);
            }
        }
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType(tenantId, maisonId, OMS_CONNECTOR_TYPE)
            .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "No OMS adapter bound for tenant/maison"));
        if (!Boolean.TRUE.equals(binding.getAuthorized())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Bound OMS adapter is not authorized");
        }
        Connector connector = connectorRepository.findById(binding.getConnectorId())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Bound OMS adapter not found"));
        if (!OMS_CONNECTOR_TYPE.equalsIgnoreCase(connector.getType()) || isPaymentConnector(connector)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Bound adapter is not an authorized OMS adapter");
        }
        ConnectorInstance instance = binding.getInstanceId() == null ? null
            : instanceRepository.findById(binding.getInstanceId()).orElse(null);
        if (instance == null) {
            instance = resolveTargetInstance(binding.getConnectorId(), null, null);
        }
        if (sellableProjectionService == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OMS sellable projection service is unavailable; refusing to synthesize availability");
        }
        Map<String, Object> result = sellableProjectionService.query(scope, connector, instance, request);
        String availabilityStatus = String.valueOf(result.get("status"));
        boolean operationSucceeded = "AVAILABLE".equalsIgnoreCase(availabilityStatus)
            || "OUT_OF_STOCK".equalsIgnoreCase(availabilityStatus);
        String operationStatus = operationSucceeded ? "COMPLETED" : "FAILED";
        recordOperation(scope, tenantId, maisonId, connector.getId(), connector.getType(),
            "availability", operationStatus, availabilityStatus, operationSucceeded,
            result.get("message") == null ? null : String.valueOf(result.get("message")),
            IntegrationRequestContext.getActor(), null);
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
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OMS sellable projection service is unavailable");
        }
        return sellableProjectionService.cached(scope, sku, channel, nodeCode, sellingEntityId);
    }

    private ConnectorInstance selectInstance(String connectorId, MaisonConnectorBinding binding, boolean bound,
                                             List<ConnectorInstance> instances, String requestedEnvironment) {
        if (instances == null || instances.isEmpty()) {
            return null;
        }
        if (bound && binding != null && binding.getInstanceId() != null && !binding.getInstanceId().isBlank()) {
            for (ConnectorInstance instance : instances) {
                if (binding.getInstanceId().equals(instance.getId())) {
                    return instance;
                }
            }
            return null;
        }
        String requested = normalizeEnvironment(requestedEnvironment);
        if (requested != null) {
            for (ConnectorInstance instance : instances) {
                if (requested.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
        }
        String fallback = normalizeEnvironment(defaultEnvironment);
        if (fallback != null) {
            for (ConnectorInstance instance : instances) {
                if (fallback.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
        }
        return instances.get(0);
    }

    private ConnectorInstance resolveTargetInstance(String connectorId, String instanceId, String environment) {
        if (instanceId != null && !instanceId.isBlank()) {
            ConnectorInstance instance = instanceRepository.findById(instanceId.trim()).orElse(null);
            if (instance == null || !connectorId.equals(instance.getConnectorId())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Adapter instance not found for adapter " + connectorId + ": " + instanceId);
            }
            if (environment != null && !environment.isBlank()
                    && !environment.trim().equalsIgnoreCase(instance.getEnvironment())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Adapter instance environment does not match requested environment: "
                        + instance.getEnvironment() + " vs " + environment);
            }
            return instance;
        }
        List<ConnectorInstance> instances = new ArrayList<>(instanceRepository.findAll());
        List<ConnectorInstance> matching = new ArrayList<>();
        for (ConnectorInstance instance : instances) {
            if (connectorId.equals(instance.getConnectorId())) matching.add(instance);
        }
        if (matching.isEmpty()) return null;
        matching.sort(Comparator
            .comparing((ConnectorInstance i) -> i.getEnvironment() == null ? "" : i.getEnvironment())
            .thenComparing(i -> i.getId() == null ? "" : i.getId()));
        String requested = normalizeEnvironment(environment);
        if (requested != null) {
            for (ConnectorInstance instance : matching) {
                if (requested.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "No adapter instance configured for environment: " + environment);
        }
        String fallback = normalizeEnvironment(defaultEnvironment);
        if (fallback != null) {
            for (ConnectorInstance instance : matching) {
                if (fallback.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
        }
        if (matching.size() == 1) return matching.get(0);
        throw new DcException(DcErrorCode.INVALID_REQUEST,
            "environment is required for connector with multiple configured instances: " + connectorId);
    }

    private ConnectorInstance resolveProbeInstance(String connectorId, String instanceId, String environment) {
        if (instanceId != null && !instanceId.isBlank()) {
            ConnectorInstance instance = instanceRepository.findById(instanceId.trim()).orElse(null);
            if (instance != null && connectorId.equals(instance.getConnectorId())) return instance;
        }
        List<ConnectorInstance> instances = new ArrayList<>(instanceRepository.findAll());
        List<ConnectorInstance> matching = new ArrayList<>();
        for (ConnectorInstance instance : instances) {
            if (connectorId.equals(instance.getConnectorId())) matching.add(instance);
        }
        if (matching.isEmpty()) return null;
        matching.sort(Comparator
            .comparing((ConnectorInstance i) -> i.getEnvironment() == null ? "" : i.getEnvironment())
            .thenComparing(i -> i.getId() == null ? "" : i.getId()));
        String requested = normalizeEnvironment(environment);
        if (requested != null) {
            for (ConnectorInstance instance : matching) {
                if (requested.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
            return null;
        }
        String fallback = normalizeEnvironment(defaultEnvironment);
        if (fallback != null) {
            for (ConnectorInstance instance : matching) {
                if (fallback.equalsIgnoreCase(instance.getEnvironment())) return instance;
            }
        }
        return matching.get(0);
    }

    private Map<String, ConnectorHealthCheck> latestLiveCheckByInstance() {
        Map<String, ConnectorHealthCheck> out = new LinkedHashMap<>();
        if (healthCheckRepository == null) return out;
        List<ConnectorHealthCheck> all = healthCheckRepository.findAllByOrderByCheckedAtDescIdDesc();
        for (ConnectorHealthCheck check : all) {
            if (!"LIVE".equalsIgnoreCase(check.getSource())) continue;
            if (check.getInstanceId() != null) out.putIfAbsent(check.getInstanceId(), check);
        }
        return out;
    }

    private Map<String, ConnectorHealthCheck> latestLiveCheckByConnector() {
        Map<String, ConnectorHealthCheck> out = new LinkedHashMap<>();
        if (healthCheckRepository == null) return out;
        List<ConnectorHealthCheck> all = healthCheckRepository.findAllByOrderByCheckedAtDescIdDesc();
        for (ConnectorHealthCheck check : all) {
            if (!"LIVE".equalsIgnoreCase(check.getSource())) continue;
            out.putIfAbsent(check.getConnectorId(), check);
        }
        return out;
    }

    private ConnectorHealthCheck latestCheckFor(String connectorId, String instanceId) {
        if (healthCheckRepository == null) return null;
        Optional<ConnectorHealthCheck> byInstance = instanceId == null ? Optional.empty()
            : healthCheckRepository.findTopByConnectorIdAndInstanceIdOrderByCheckedAtDescIdDesc(connectorId, instanceId);
        if (byInstance.isPresent() && "LIVE".equalsIgnoreCase(byInstance.get().getSource())) {
            return byInstance.get();
        }
        List<ConnectorHealthCheck> recent = healthCheckRepository
            .findByConnectorIdOrderByCheckedAtDescIdDesc(connectorId, PageRequest.of(0, 10));
        for (ConnectorHealthCheck check : recent) {
            if (!"LIVE".equalsIgnoreCase(check.getSource())) continue;
            if (instanceId == null || check.getInstanceId() == null
                    || instanceId.equals(check.getInstanceId())) {
                return check;
            }
        }
        return null;
    }

    private String resolveHealthGate(boolean oms, boolean disabled, boolean instanceConfigured,
                                     boolean probed, String effectiveStatus, boolean bindingInstanceMissing) {
        if (!oms) return "NOT_APPLICABLE";
        if (disabled) return "DISABLED";
        if (!instanceConfigured || bindingInstanceMissing) return "NO_INSTANCE";
        if (probed) {
            return "healthy".equalsIgnoreCase(effectiveStatus) ? "HEALTHY" : "UNHEALTHY";
        }
        return "UNPROBED_ACK_REQUIRED";
    }

    private DcException rejectSwitch(TransactionScope scope, String connectorId, String reason,
                                     String actor, String message, DcErrorCode code) {
        if (scope != null && !isGroupScope(scope) && scope.getMaisonId() != null
                && !scope.getMaisonId().isBlank()) {
            recordOperation(scope, scope.getTenantId(), scope.getMaisonId(), connectorId == null ? "unknown" : connectorId,
                OMS_CONNECTOR_TYPE, "switch_rejected", "FAILED", null, false, message, actor, null);
            if (auditBridge != null) {
                auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(), actor,
                    "OMS_SWITCH", "CONNECTOR_BINDING", connectorId == null ? "unknown" : connectorId, "FAIL",
                    TraceContext.getTraceId().orElse(null), null, message);
            }
        }
        return new DcException(code, message);
    }

    private void recordOperation(TransactionScope scope, String tenantId, String maisonId,
                                 String connectorId, String connectorType, String action,
                                 String status, String availabilityStatus, boolean success,
                                 String message, String actor, String relatedConnectorId) {
        if (operationEventRepository == null || tenantId == null || maisonId == null) return;
        try {
            ConnectorOperationEvent event = new ConnectorOperationEvent();
            event.setTenantId(tenantId);
            event.setMaisonId(maisonId);
            event.setConnectorId(connectorId == null || connectorId.isBlank() ? "unknown" : connectorId);
            event.setConnectorType(connectorType);
            event.setAction(action);
            event.setStatus(status);
            event.setAvailabilityStatus(availabilityStatus);
            event.setSuccess(success);
            event.setMessage(truncate(message, 512));
            event.setRelatedConnectorId(relatedConnectorId);
            event.setActor(actor);
            event.setTraceId(TraceContext.getTraceId().orElse(null));
            event.setOperatedAt(LocalDateTime.now());
            operationEventRepository.save(event);
        } catch (Exception e) {
            log.warn("[IntegrationGovernance] Failed to record operation event {}: {}", action, e.getMessage());
        }
    }

    private Specification<OmsSwitchHistory> historySpec(String tenantId, String maisonId, Map<String, String> filters) {
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        String connectorId = trimToNull(safeFilters.get("connectorId"));
        String operator = trimToNull(safeFilters.get("operator"));
        LocalDateTime from = parseHistoryTime(safeFilters.get("from"), false);
        LocalDateTime to = parseHistoryTime(safeFilters.get("to"), true);
        return (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            predicates.add(cb.equal(root.get("maisonId"), maisonId));
            if (connectorId != null) {
                predicates.add(cb.or(
                    cb.equal(root.get("fromConnectorId"), connectorId),
                    cb.equal(root.get("toConnectorId"), connectorId)));
            }
            if (operator != null) {
                predicates.add(cb.like(cb.lower(root.get("operatedBy")), "%" + operator.toLowerCase(Locale.ROOT) + "%"));
            }
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("operatedAt"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("operatedAt"), to));
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    private LocalDateTime parseHistoryTime(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        try {
            if (value.length() == 10) {
                LocalDate date = LocalDate.parse(value);
                return endOfDay ? date.atTime(23, 59, 59, 999_000_000) : date.atStartOfDay();
            }
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid date/time filter: " + raw);
        }
    }

    private Map<String, Object> historyRow(OmsSwitchHistory entry) {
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
        return row;
    }

    private boolean matchesFilters(Map<String, Object> view, Map<String, String> filters) {
        if (filters == null || filters.isEmpty()) return true;
        String q = trimToNull(filters.get("q"));
        if (q != null) {
            String needle = q.toLowerCase(Locale.ROOT);
            boolean matched = false;
            for (String key : List.of("id", "connectorId", "name", "type", "description", "owner", "source")) {
                Object value = view.get(key);
                if (value != null && String.valueOf(value).toLowerCase(Locale.ROOT).contains(needle)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) return false;
        }
        String type = trimToNull(filters.get("type"));
        if (type != null && !type.equalsIgnoreCase(String.valueOf(view.get("type")))) return false;
        String status = trimToNull(filters.get("status"));
        if (status != null) {
            String effectiveStatus = String.valueOf(view.get("status"));
            if ("healthy".equalsIgnoreCase(status)) {
                if (!(Boolean.TRUE.equals(view.get("probed"))
                        && "healthy".equalsIgnoreCase(effectiveStatus))) return false;
            } else if ("unprobed".equalsIgnoreCase(status)) {
                if (Boolean.TRUE.equals(view.get("probed")) || "disabled".equalsIgnoreCase(effectiveStatus)) return false;
            } else if (!status.equalsIgnoreCase(effectiveStatus)) {
                return false;
            }
        }
        if (!matchesBooleanFilter(view, filters.get("probed"), "probed", false)) return false;
        if (!matchesBooleanFilter(view, filters.get("bound"), "bound", true)) return false;
        if (!matchesBooleanFilter(view, filters.get("authorized"), "authorized", true)) return false;
        if (!matchesBooleanFilter(view, filters.get("switchable"), "switchable", true)) return false;
        String environment = trimToNull(filters.get("environment"));
        if (environment != null && !environment.equalsIgnoreCase(String.valueOf(view.get("environment")))) return false;
        String source = trimToNull(filters.get("source"));
        if (source != null) {
            String actual = String.valueOf(view.get("source"));
            if ("simulated".equalsIgnoreCase(source) && !actual.toUpperCase(Locale.ROOT).contains("SIMULATOR")) return false;
            if ("live".equalsIgnoreCase(source) && !actual.toUpperCase(Locale.ROOT).contains("_HTTP")) return false;
        }
        return true;
    }

    private boolean matchesBooleanFilter(Map<String, Object> view, String raw, String key, boolean allowMissing) {
        String value = trimToNull(raw);
        if (value == null) return true;
        boolean expected = "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
        Object actual = view.get(key);
        if (allowMissing && actual == null) return !expected;
        return Boolean.TRUE.equals(actual) == expected;
    }

    private AuthorizationDecision resolveAuthorization(String tenantId, String maisonId, String connectorId,
                                                       MaisonConnectorBinding current) {
        if (current != null && connectorId.equals(current.getConnectorId())) {
            boolean ok = Boolean.TRUE.equals(current.getAuthorized());
            return new AuthorizationDecision(ok, ok ? "BINDING" : "BINDING_UNAUTHORIZED", true);
        }
        if (authorizationRepository != null) {
            Optional<OmsConnectorAuthorization> explicit = authorizationRepository
                .findByTenantIdAndMaisonIdAndConnectorId(tenantId, maisonId, connectorId);
            if (explicit.isPresent()) {
                OmsConnectorAuthorization authorization = explicit.get();
                boolean ok = Boolean.TRUE.equals(authorization.getAuthorized());
                return new AuthorizationDecision(ok,
                    ok ? firstNonBlank(authorization.getAuthorizationSource(), "ADMIN") : "DENIED", true);
            }
        }
        return new AuthorizationDecision(false, "NONE", true);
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

    private static String defaultProvider(Connector connector) {
        if (connector == null) return "GENERIC";
        if ("oms".equalsIgnoreCase(connector.getType())) {
            return OmsProviderProfile.resolve(connector, null).code();
        }
        return "GENERIC";
    }

    private static String normalizeEnvironment(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("dev".equals(normalized) || "local".equals(normalized)) return "non-prod";
        return normalized;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String csvCell(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value);
        if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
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
                "Synthetic OMS A adapter for non-production simulation", "BAISON", "BAISON_V1");
            seedConnector("oms-baison-canary", "OMS-Baison Canary", "oms", "2.2.0", "healthy", true, "INTEGRATION",
                "Synthetic OMS A canary adapter for switch verification", "BAISON", "BAISON_V1");
            seedConnector("oms-baozun", "OMS-Baozun", "oms", "1.8.3", "healthy", true, "INTEGRATION",
                "Synthetic OMS B adapter for non-production simulation", "BAOZUN", "BAOZUN_V1");
            seedConnector("sap-po", "SAP-PO", "sap", "4.0.0", "healthy", true, "INTEGRATION",
                "Read-only enterprise master data reference adapter", "GENERIC", null);
            seedConnector("crm-webpower", "Webpower", "crm", "1.0.0", "disabled", true, "INTEGRATION",
                "CRM adapter disabled in local synthetic environment", "GENERIC", null);
            seedConnector("logi-sf", "SF Express", "logistics", "1.2.0", "healthy", true, "INTEGRATION",
                "Logistics adapter (synthetic)", "GENERIC", null);
            seedConnector("channel-tmall", "Tmall", "channel", "2.0.0", "healthy", true, "INTEGRATION",
                "Channel adapter (synthetic)", "GENERIC", null);
            seedConnector("payment-alipay", "Alipay (Payment Runtime)", "payment", "3.0.1", "healthy", true, "PAYMENT",
                "Owned by Payment Runtime; read-only in Integration landscape", "GENERIC", null);
            seedConnector("payment-wechat", "WeChat Pay (Payment Runtime)", "payment", "2.5.0", "healthy", true, "PAYMENT",
                "Owned by Payment Runtime; read-only in Integration landscape", "GENERIC", null);
            seedBinding("maison-a", "maison-a", "oms", "oms-baison");
            seedBinding("maison-b", "maison-b", "oms", "oms-baozun");
            seedAuthorization("maison-a", "maison-a", "oms-baison", "SEED");
            seedAuthorization("maison-a", "maison-a", "oms-baison-canary", "SEED");
            seedAuthorization("maison-b", "maison-b", "oms-baozun", "SEED");
            log.info("[Synthetic] Integration adapter landscape seed ready");
        } catch (Exception e) {
            log.warn("[Synthetic] Integration seed failed: {}", e.getMessage());
        }
    }

    private void seedConnector(String id, String name, String type, String version, String status,
                               boolean simulated, String owner, String description,
                               String provider, String mappingProfile) {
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
        instance.setProvider(provider);
        instance.setMappingProfile(mappingProfile);
        instance.setAuthMode("NONE");
        instance.setHealthPath("/health");
        instance.setConfigSource("SYNTHETIC_SEED");
        instance.setConfigVersion("seed-v1");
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
