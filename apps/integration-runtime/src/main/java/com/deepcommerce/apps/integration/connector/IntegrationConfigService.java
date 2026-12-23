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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Governed declarative connector/instance configuration import. This is the non-seed
 * provisioning path for production integrations and is feature-flagged off by default.
 * Credentials are accepted only as non-secret references (env:/config:/secret:).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationConfigService {

    private static final Set<String> CONFIG_TYPES = Set.of("oms", "logistics", "sap", "crm", "channel");
    private static final Set<String> AUTH_MODES = Set.of("NONE", "BEARER", "API_KEY");
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{1,63}$");
    private static final Pattern ENV_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{1,31}$");

    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Value("${ce.integration.config-apply.enabled:false}")
    private boolean configApplyEnabled;

    /**
     * Returns the declarative editable definition of one connector (connector fields +
     * instances) for the configuration editor. Requires the config permission; payment
     * connectors are owned by Payment Runtime and are rejected.
     */
    public Map<String, Object> getConnectorConfig(String connectorId) {
        TransactionScopeContext.require();
        String id = text(connectorId);
        if (id == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "connectorId is required");
        }
        Connector connector = connectorRepository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Connector not found: " + id));
        if ("payment".equalsIgnoreCase(connector.getType())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Payment connectors are owned by Payment Runtime");
        }
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("id", connector.getId());
        config.put("name", connector.getName());
        config.put("type", connector.getType());
        config.put("version", connector.getVersion());
        config.put("status", connector.getStatus());
        config.put("owner", connector.getOwner());
        config.put("simulated", connector.getSimulated());
        config.put("description", connector.getDescription());

        List<ConnectorInstance> instances = new ArrayList<>();
        for (ConnectorInstance instance : instanceRepository.findAll()) {
            if (instance != null && id.equals(instance.getConnectorId())) {
                instances.add(instance);
            }
        }
        instances.sort(Comparator.comparing(instance -> instance.getId() == null ? "" : instance.getId()));
        List<Map<String, Object>> instanceViews = new ArrayList<>();
        for (ConnectorInstance instance : instances) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", instance.getId());
            view.put("environment", instance.getEnvironment());
            view.put("endpoint", instance.getEndpoint());
            view.put("authMode", instance.getAuthMode());
            view.put("credentialRef", instance.getCredentialRef());
            view.put("provider", instance.getProvider());
            view.put("mappingProfile", instance.getMappingProfile());
            view.put("healthPath", instance.getHealthPath());
            view.put("timeoutMs", instance.getTimeoutMs());
            view.put("status", instance.getStatus());
            view.put("version", instance.getVersion());
            view.put("simulated", instance.getSimulated());
            view.put("configSource", instance.getConfigSource());
            view.put("configVersion", instance.getConfigVersion());
            instanceViews.add(view);
        }
        config.put("instances", instanceViews);
        return config;
    }

    public Map<String, Object> validateConfig(Map<String, Object> body) {
        return process(body, false);
    }

    @Transactional
    public Map<String, Object> applyConfig(Map<String, Object> body) {
        if (!configApplyEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Declarative connector configuration apply is disabled in this environment");
        }
        return process(body, true);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> process(Map<String, Object> body, boolean apply) {
        TransactionScope scope = TransactionScopeContext.require();
        if (body == null || !(body.get("connectors") instanceof List<?> rawConnectors) || rawConnectors.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "connectors must be a non-empty array");
        }
        List<Map<String, Object>> definitions = new ArrayList<>();
        for (Object raw : rawConnectors) {
            if (!(raw instanceof Map<?, ?> map)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Each connector definition must be an object");
            }
            definitions.add((Map<String, Object>) map);
        }
        List<String> errors = new ArrayList<>();
        List<String> changes = new ArrayList<>();
        List<Connector> connectorsToSave = new ArrayList<>();
        List<ConnectorInstance> instancesToSave = new ArrayList<>();
        Set<String> seenConnectors = new java.util.HashSet<>();
        Set<String> seenInstances = new java.util.HashSet<>();

        for (Map<String, Object> def : definitions) {
            String prefix = "connector[" + text(def.get("id")) + "]";
            String id = text(def.get("id"));
            if (id == null || !ID_PATTERN.matcher(id).matches()) {
                errors.add(prefix + ".id must match " + ID_PATTERN.pattern());
                continue;
            }
            if (!seenConnectors.add(id)) {
                errors.add(prefix + " is duplicated");
                continue;
            }
            String name = text(def.get("name"));
            if (name == null) errors.add(prefix + ".name is required");
            String type = text(def.get("type"));
            if (type == null || !CONFIG_TYPES.contains(type.toLowerCase(Locale.ROOT))) {
                errors.add(prefix + ".type must be one of " + CONFIG_TYPES + " (Payment connectors are owned by Payment Runtime)");
                continue;
            }
            type = type.toLowerCase(Locale.ROOT);
            String version = text(def.get("version"));
            if (version == null) errors.add(prefix + ".version is required");
            String status = firstNonBlank(text(def.get("status")), "unknown");
            String owner = firstNonBlank(text(def.get("owner")), "INTEGRATION");
            boolean simulated = Boolean.TRUE.equals(def.get("simulated"));
            String description = text(def.get("description"));

            Connector existingConnector = connectorRepository.findById(id).orElse(null);
            if (existingConnector != null && Boolean.TRUE.equals(existingConnector.getRetired())) {
                errors.add(prefix + " is retired (read-only); restore it before applying configuration");
                continue;
            }
            if (existingConnector != null && existingConnector.getType() != null
                    && !existingConnector.getType().equalsIgnoreCase(type)) {
                errors.add(prefix + ".type cannot change from " + existingConnector.getType() + " to " + type);
                continue;
            }

            List<Map<String, Object>> instanceDefs = new ArrayList<>();
            if (!(def.get("instances") instanceof List<?> rawInstances) || rawInstances.isEmpty()) {
                errors.add(prefix + ".instances must be a non-empty array");
                continue;
            }
            for (Object rawInstance : rawInstances) {
                if (!(rawInstance instanceof Map<?, ?> instanceMap)) {
                    errors.add(prefix + ".instances entries must be objects");
                    continue;
                }
                instanceDefs.add((Map<String, Object>) instanceMap);
            }
            if (instanceDefs.isEmpty()) continue;

            List<ConnectorInstance> parsedInstances = new ArrayList<>();
            for (Map<String, Object> inst : instanceDefs) {
                String iid = text(inst.get("id"));
                String iprefix = prefix + ".instance[" + iid + "]";
                if (iid == null || !ID_PATTERN.matcher(iid).matches()) {
                    errors.add(iprefix + ".id must match " + ID_PATTERN.pattern());
                    continue;
                }
                if (!seenInstances.add(iid)) {
                    errors.add(iprefix + " is duplicated");
                    continue;
                }
                String environment = text(inst.get("environment"));
                if (environment == null || !ENV_PATTERN.matcher(environment).matches()) {
                    errors.add(iprefix + ".environment is invalid");
                }
                String endpoint = text(inst.get("endpoint"));
                boolean httpEndpoint = endpoint != null
                    && (endpoint.startsWith("http://") || endpoint.startsWith("https://"));
                boolean simEndpoint = endpoint != null && endpoint.startsWith("sim://");
                if (!httpEndpoint && !simEndpoint) {
                    errors.add(iprefix + ".endpoint must be http(s):// or sim://");
                }
                String authMode = firstNonBlank(text(inst.get("authMode")), "NONE").toUpperCase(Locale.ROOT);
                if (!AUTH_MODES.contains(authMode)) {
                    errors.add(iprefix + ".authMode must be one of " + AUTH_MODES);
                }
                String credentialRef = text(inst.get("credentialRef"));
                if (!"NONE".equals(authMode)) {
                    if (credentialRef == null || !(credentialRef.startsWith("env:")
                            || credentialRef.startsWith("config:") || credentialRef.startsWith("secret:"))) {
                        errors.add(iprefix + ".credentialRef must be a non-secret reference (env:/config:/secret:)");
                    }
                }
                String mappingProfile = text(inst.get("mappingProfile"));
                if (mappingProfile != null && OmsProviderProfile.fromCode(mappingProfile) == null) {
                    errors.add(iprefix + ".mappingProfile is not a supported provider profile: " + mappingProfile);
                }
                String provider = text(inst.get("provider"));
                if (provider != null && OmsProviderProfile.fromCode(provider) == null) {
                    errors.add(iprefix + ".provider is not a supported provider: " + provider);
                }
                String healthPath = firstNonBlank(text(inst.get("healthPath")), "/health");
                if (!healthPath.startsWith("/")) {
                    errors.add(iprefix + ".healthPath must start with /");
                }
                Integer timeoutMs = inst.get("timeoutMs") instanceof Number n ? n.intValue() : null;
                if (timeoutMs != null && (timeoutMs < 100 || timeoutMs > 60000)) {
                    errors.add(iprefix + ".timeoutMs must be between 100 and 60000");
                }
                String instStatus = firstNonBlank(text(inst.get("status")), status);
                String instVersion = firstNonBlank(text(inst.get("version")), version);
                boolean instSimulated = inst.get("simulated") instanceof Boolean b
                    ? b : (simulated || simEndpoint);

                ConnectorInstance existingInstance = instanceRepository.findById(iid).orElse(null);
                if (existingInstance != null && existingInstance.getConnectorId() != null
                        && !existingInstance.getConnectorId().equals(id)) {
                    errors.add(iprefix + " belongs to connector " + existingInstance.getConnectorId());
                    continue;
                }
                ConnectorInstance entity = existingInstance == null ? new ConnectorInstance() : existingInstance;
                entity.setId(iid);
                entity.setConnectorId(id);
                entity.setEnvironment(environment);
                entity.setEndpoint(endpoint);
                entity.setStatus(firstNonBlank(instStatus, "unknown"));
                entity.setVersion(instVersion);
                entity.setSimulated(instSimulated);
                entity.setProvider(firstNonBlank(provider, type.equals("oms") ? "BAISON" : "GENERIC"));
                entity.setMappingProfile(mappingProfile);
                entity.setAuthMode(authMode);
                entity.setCredentialRef(credentialRef);
                entity.setHealthPath(healthPath);
                entity.setTimeoutMs(timeoutMs);
                entity.setConfigSource(firstNonBlank(text(inst.get("configSource")), "DECLARATIVE_API"));
                entity.setConfigVersion(firstNonBlank(text(inst.get("configVersion")), "v1"));
                if (inst.get("enabled") instanceof Boolean enabledFlag) {
                    entity.setEnabled(enabledFlag);
                    entity.setLifecycleChangedAt(java.time.LocalDateTime.now());
                    entity.setLifecycleChangedBy(com.deepcommerce.apps.integration.connector.IntegrationRequestContext.getActor());
                }
                parsedInstances.add(entity);
                if (apply) {
                    changes.add((existingInstance == null ? "CREATE " : "UPDATE ") + "instance " + iid);
                }
            }
            if (errors.isEmpty()) {
                Connector connector = existingConnector == null ? new Connector() : existingConnector;
                connector.setId(id);
                connector.setName(firstNonBlank(name, id));
                connector.setType(type);
                connector.setVersion(version);
                connector.setStatus(status);
                connector.setSimulated(simulated);
                connector.setOwner(owner);
                connector.setDescription(description);
                connectorsToSave.add(connector);
                instancesToSave.addAll(parsedInstances);
                if (apply) {
                    changes.add((existingConnector == null ? "CREATE " : "UPDATE ") + "connector " + id);
                }
            }
        }

        if (!errors.isEmpty()) {
            Map<String, Object> invalid = new LinkedHashMap<>();
            invalid.put("valid", false);
            invalid.put("dryRun", !apply);
            invalid.put("errors", errors);
            return invalid;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("valid", true);
        result.put("dryRun", !apply);
        result.put("connectorCount", connectorsToSave.size());
        result.put("instanceCount", instancesToSave.size());
        result.put("changes", changes);
        if (!apply) {
            return result;
        }
        for (Connector connector : connectorsToSave) {
            connectorRepository.save(connector);
        }
        for (ConnectorInstance instance : instancesToSave) {
            instanceRepository.save(instance);
        }
        String traceId = TraceContext.getTraceId().orElse(null);
        if (auditBridge != null) {
            auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                IntegrationRequestContext.getActor(),
                "CONNECTOR_CONFIG_APPLY", "CONNECTOR_CONFIG", "declarative-config", "SUCCESS", traceId,
                null, "connectors=" + connectorsToSave.size() + ",instances=" + instancesToSave.size());
        }
        result.put("applied", true);
        return result;
    }

    private static String text(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
