package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only aggregate for the Platform Readiness console page. Aggregates real data from
 * integration-runtime (spokes/readiness/telemetry/sync checkpoints), management-runtime
 * (notification/MyAccess/social-login status), runtime actuator messaging metrics and
 * permission catalog metadata. Unavailable dependencies are reported explicitly; nothing
 * is fabricated.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransformationReadinessService {

    private final WebClient.Builder webClientBuilder;
    private final RuntimeMetricsService runtimeMetricsService;
    private final PendingEventRepository pendingEventRepository;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationUrl;

    @Value("${service.management.url:http://management-runtime:8080}")
    private String managementUrl;

    @Value("${ce.admin.readiness.timeout-ms:1500}")
    private long timeoutMs;

    @Value("${ce.admin.modules.notification-enabled:false}")
    private boolean notificationModuleEnabled;

    @Value("${ce.admin.modules.myaccess-enabled:false}")
    private boolean myaccessModuleEnabled;

    @Value("${ce.admin.modules.social-login-enabled:false}")
    private boolean socialLoginModuleEnabled;

    @Value("${ce.admin.modules.customization-enabled:false}")
    private boolean customizationModuleEnabled;

    @Value("${ce.admin.modules.channels-extended-enabled:false}")
    private boolean channelsExtendedModuleEnabled;

    @Value("${ce.admin.modules.psp-live-enabled:false}")
    private boolean pspLiveModuleEnabled;

    @Value("${ce.admin.modules.risk-live-enabled:false}")
    private boolean riskLiveModuleEnabled;

    @Value("${ce.internal.auth.signing-enabled:false}")
    private boolean internalSigningEnabled;

    @Value("${ce.admin.identity.revocation.enabled:false}")
    private boolean identityRevocationEnabled;

    public Map<String, Object> readiness() {
        long timeout = Math.max(timeoutMs, 100);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", Instant.now().toString());

        Map<String, Object> spokesBlock = fetchSpokes(timeout);
        out.put("spokes", spokesBlock);
        out.put("sync", fetch("integration", "/api/v1/integrations/sync/status", timeout));

        Map<String, Object> modules = new LinkedHashMap<>();
        modules.put("channelsExtended", channelsExtendedModuleEnabled);
        modules.put("notification", notificationModuleEnabled);
        modules.put("myaccess", myaccessModuleEnabled);
        modules.put("socialLogin", socialLoginModuleEnabled);
        modules.put("customization", customizationModuleEnabled);
        modules.put("pspLive", pspLiveModuleEnabled);
        modules.put("riskLive", riskLiveModuleEnabled);
        modules.put("identityRevocation", identityRevocationEnabled);
        modules.put("internalSignedServiceAuth", internalSigningEnabled);
        out.put("modules", modules);

        out.put("notificationStatus", fetch("management", "/api/v1/notifications/status", timeout));
        out.put("myaccessStatus", fetch("management", "/api/v1/identity/myaccess/status", timeout));
        out.put("socialLoginStatus", fetch("management", "/api/v1/identity/social-login/status", timeout));

        Map<String, Object> events = new LinkedHashMap<>();
        Map<String, Object> runtime = runtimeMetricsService.snapshot();
        List<Map<String, Object>> targets = new ArrayList<>();
        if (runtime.get("targets") instanceof List<?> rawTargets) {
            for (Object raw : rawTargets) {
                if (!(raw instanceof Map<?, ?> target)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("service", target.get("service"));
                row.put("available", target.get("available"));
                row.put("error", target.get("error"));
                row.put("messaging", target.get("messaging"));
                targets.add(row);
            }
        }
        events.put("runtimes", targets);
        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("pending", pendingEventRepository.countByStatus("PENDING"));
        pending.put("retrying", pendingEventRepository.countByStatus("RETRYING"));
        pending.put("failed", pendingEventRepository.countByStatus("FAILED"));
        events.put("pendingEvents", pending);
        out.put("events", events);

        Map<String, Object> permissions = new LinkedHashMap<>();
        permissions.put("riskLevels", Map.of("low", "LOW", "medium", "MEDIUM", "high", "HIGH"));
        permissions.put("highRiskPermissions", PermissionCatalog.highRiskPermissions());
        permissions.put("stepUpPolicy", "MFA required (acr=mfa / amr contains mfa/otp) for HIGH-risk permissions");
        out.put("permissions", permissions);
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchSpokes(long timeout) {
        Map<String, Object> block = new LinkedHashMap<>();
        Map<String, Object> readiness = fetch("integration", "/api/v1/integrations/spokes", timeout);
        Map<String, Object> telemetry = fetch("integration", "/api/v1/integrations/spokes/telemetry", timeout);
        block.put("readiness", readiness);
        block.put("telemetry", telemetry);
        block.put("available", Boolean.TRUE.equals(readiness.get("available"))
            && Boolean.TRUE.equals(telemetry.get("available")));
        return block;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetch(String target, String path, long timeout) {
        Map<String, Object> result = new LinkedHashMap<>();
        String base = "integration".equals(target) ? integrationUrl : managementUrl;
        try {
            WebClient.RequestHeadersSpec<?> spec = webClientBuilder.baseUrl(base).build()
                .get().uri(path);
            HttpServletRequest request = currentRequest();
            if (request != null) {
                for (String header : new String[]{
                    "Authorization", "X-CE-Tenant-Id", "X-CE-Maison-Id", "X-CE-Market-Id",
                    "X-CE-Selling-Entity-Id", "X-CE-Workspace-Id", "X-CE-Workspace-Type"}) {
                    String value = request.getHeader(header);
                    if (value != null && !value.isBlank()) {
                        spec = spec.header(header, value);
                    }
                }
            }
            Map<?, ?> response = spec.retrieve().bodyToMono(Map.class)
                .block(Duration.ofMillis(timeout));
            result.put("available", true);
            if (response != null && response.get("data") != null) {
                result.put("data", response.get("data"));
            } else if (response != null) {
                result.put("data", response);
            } else {
                result.put("data", null);
            }
        } catch (WebClientResponseException e) {
            result.put("available", false);
            result.put("status", e.getStatusCode().value());
            result.put("error", "HTTP " + e.getStatusCode().value());
        } catch (Exception e) {
            result.put("available", false);
            result.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return result;
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }
}
