package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.trace.TraceContext;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Performs bounded live health probes for HTTP(S) connector instances and persists the
 * result. Simulated/non-HTTP connectors are never reported as live healthy; they return an
 * explicit SIMULATED_UNPROBED outcome and are not persisted as LIVE health checks.
 */
@Slf4j
@Service
public class ConnectorHealthProbeService {

    private static final int MAX_RECENT_CHECKS = 100;

    private final ConnectorHealthCheckRepository healthCheckRepository;
    private final ConnectorRepository connectorRepository;
    private final ConnectorInstanceRepository instanceRepository;

    @Autowired(required = false)
    private ConnectorCredentialResolver credentialResolver;

    @Value("${ce.integration.health-probe.enabled:false}")
    private boolean probeEnabled;

    @Value("${ce.integration.oms.timeout-ms:1500}")
    private long timeoutMs;

    private final AtomicBoolean scheduledRunning = new AtomicBoolean(false);

    public ConnectorHealthProbeService(ConnectorHealthCheckRepository healthCheckRepository,
                                       ConnectorRepository connectorRepository,
                                       ConnectorInstanceRepository instanceRepository) {
        this.healthCheckRepository = healthCheckRepository;
        this.connectorRepository = connectorRepository;
        this.instanceRepository = instanceRepository;
    }

    public boolean isEnabled() {
        return probeEnabled;
    }

    public Map<String, Object> probe(Connector connector, ConnectorInstance instance) {
        if (connector == null) {
            throw new IllegalArgumentException("Connector is required for probe");
        }
        String endpoint = instance == null ? null : instance.getEndpoint();
        boolean httpEndpoint = endpoint != null
            && (endpoint.startsWith("http://") || endpoint.startsWith("https://"));
        boolean flaggedSimulated = Boolean.TRUE.equals(connector.getSimulated())
            || (instance != null && Boolean.TRUE.equals(instance.getSimulated()));
        boolean simulated = flaggedSimulated || !httpEndpoint;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("connectorId", connector.getId());
        result.put("instanceId", instance == null ? null : instance.getId());
        result.put("environment", instance == null ? null : instance.getEnvironment());

        if (simulated) {
            String source = (isOms(connector) ? "OMS_SIMULATOR:" : "SIMULATOR:") + connector.getId();
            result.put("status", "unknown");
            result.put("probed", false);
            result.put("healthSource", "SIMULATED_UNPROBED");
            result.put("healthDetail", "Simulated connector status has not been verified by a live health probe");
            result.put("reason", "SIMULATED_UNPROBED");
            result.put("lastCheckedAt", null);
            result.put("latencyMs", null);
            result.put("source", source);
            result.put("skipped", true);
            return result;
        }

        long start = System.nanoTime();
        String status;
        String reason;
        String detail;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/json");
        ConnectorCredentialResolver.ResolvedAuth auth =
            credentialResolver == null ? new ConnectorCredentialResolver.ResolvedAuth(Map.of(), null, null)
                : credentialResolver.resolve(instance);
        if (!auth.ok()) {
            status = "unhealthy";
            reason = auth.errorCode();
            detail = auth.errorMessage();
        } else {
            headers.putAll(auth.headers());
            try {
                String base = endpoint.replaceAll("/+$", "");
                String path = instance == null || instance.getHealthPath() == null || instance.getHealthPath().isBlank()
                    ? "/health" : instance.getHealthPath().trim();
                if (!path.startsWith("/")) path = "/" + path;
                long effectiveTimeout = timeoutMs;
                if (instance != null && instance.getTimeoutMs() != null && instance.getTimeoutMs() > 0) {
                    effectiveTimeout = Math.min(effectiveTimeout, instance.getTimeoutMs());
                }
                InternalHttpClient.Response response = InternalHttpClient.get(
                    base + path, headers, Duration.ofMillis(Math.max(effectiveTimeout, 100)));
                if (response.status() >= 200 && response.status() < 300) {
                    status = "healthy";
                    reason = "PROBE_OK";
                    detail = "HTTP " + response.status();
                } else if (response.status() == 401 || response.status() == 403) {
                    status = "unhealthy";
                    reason = "AUTH_ERROR";
                    detail = "OMS authentication/authorization failed (HTTP " + response.status() + ")";
                } else if (response.status() == 400 || response.status() == 404 || response.status() == 422) {
                    status = "unhealthy";
                    reason = "CONFIG_ERROR";
                    detail = "Health endpoint returned HTTP " + response.status();
                } else {
                    status = "unhealthy";
                    reason = "UNAVAILABLE";
                    detail = "Health endpoint returned HTTP " + response.status();
                }
            } catch (InternalHttpClient.InternalHttpException e) {
                status = "unhealthy";
                reason = e.isTimeout() ? "TIMEOUT" : "UNREACHABLE";
                detail = e.isTimeout() ? "Health probe timed out" : "Health probe failed: " + e.getMessage();
            } catch (Exception e) {
                status = "unhealthy";
                reason = "UNREACHABLE";
                detail = "Health probe failed: " + e.getClass().getSimpleName();
            }
        }
        int latency = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - start) / 1_000_000L);
        LocalDateTime checkedAt = LocalDateTime.now();
        ConnectorHealthCheck check = new ConnectorHealthCheck();
        check.setConnectorId(connector.getId());
        check.setInstanceId(instance == null ? null : instance.getId());
        check.setEnvironment(instance == null ? null : instance.getEnvironment());
        check.setStatus(status);
        check.setSource("LIVE");
        check.setReason(reason);
        check.setDetail(detail);
        check.setLatencyMs(latency);
        check.setTraceId(TraceContext.getTraceId().orElse(null));
        check.setCheckedAt(checkedAt);
        ConnectorHealthCheck saved = healthCheckRepository.save(check);

        result.put("id", saved == null ? null : saved.getId());
        result.put("status", status);
        result.put("probed", true);
        result.put("healthSource", "PROBE");
        result.put("healthDetail", detail);
        result.put("reason", reason);
        result.put("lastCheckedAt", checkedAt.toString());
        result.put("latencyMs", latency);
        result.put("source", (isOms(connector) ? "OMS_HTTP:" : "HTTP:") + connector.getId());
        result.put("skipped", false);
        return result;
    }

    public List<Map<String, Object>> recentChecks(String connectorId, Integer limit) {
        int safeLimit = limit == null ? 20 : Math.max(1, Math.min(limit, MAX_RECENT_CHECKS));
        List<ConnectorHealthCheck> rows = connectorId == null || connectorId.isBlank()
            ? healthCheckRepository.findAllByOrderByCheckedAtDescIdDesc(PageRequest.of(0, safeLimit))
            : healthCheckRepository.findByConnectorIdOrderByCheckedAtDescIdDesc(connectorId.trim(),
                PageRequest.of(0, safeLimit));
        List<Map<String, Object>> out = new ArrayList<>();
        for (ConnectorHealthCheck row : rows) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", row.getId());
            view.put("connectorId", row.getConnectorId());
            view.put("instanceId", row.getInstanceId());
            view.put("environment", row.getEnvironment());
            view.put("status", row.getStatus());
            view.put("source", row.getSource());
            view.put("reason", row.getReason());
            view.put("detail", row.getDetail());
            view.put("latencyMs", row.getLatencyMs());
            view.put("traceId", row.getTraceId());
            view.put("checkedAt", row.getCheckedAt() == null ? null : row.getCheckedAt().toString());
            out.add(view);
        }
        return out;
    }

    /**
     * Optional scheduled probe loop (disabled by default via ce.integration.health-probe.enabled).
     * Probes one live HTTP instance per connector; simulated connectors are skipped.
     */
    @Scheduled(fixedDelayString = "${ce.integration.health-probe.interval-ms:60000}",
        initialDelayString = "${ce.integration.health-probe.initial-delay-ms:30000}")
    @SchedulerLock(name = "integrationHealthProbe", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    public void scheduledProbe() {
        if (!probeEnabled) return;
        if (!scheduledRunning.compareAndSet(false, true)) return;
        try {
            Map<String, List<ConnectorInstance>> byConnector = new LinkedHashMap<>();
            for (ConnectorInstance instance : instanceRepository.findAll()) {
                byConnector.computeIfAbsent(instance.getConnectorId(), k -> new ArrayList<>()).add(instance);
            }
            for (Connector connector : connectorRepository.findAllByOrderByTypeAscNameAsc()) {
                List<ConnectorInstance> instances = byConnector.getOrDefault(connector.getId(), List.of());
                ConnectorInstance live = null;
                for (ConnectorInstance candidate : instances) {
                    if (!Boolean.TRUE.equals(candidate.getSimulated())
                            && candidate.getEndpoint() != null
                            && (candidate.getEndpoint().startsWith("http://")
                                || candidate.getEndpoint().startsWith("https://"))) {
                        live = candidate;
                        break;
                    }
                }
                if (live == null) continue;
                try {
                    probe(connector, live);
                } catch (Exception e) {
                    log.warn("[HealthProbe] Connector {} probe failed: {}", connector.getId(), e.getMessage());
                }
            }
        } finally {
            scheduledRunning.set(false);
        }
    }

    private static boolean isOms(Connector connector) {
        return connector != null && "oms".equalsIgnoreCase(connector.getType());
    }
}
