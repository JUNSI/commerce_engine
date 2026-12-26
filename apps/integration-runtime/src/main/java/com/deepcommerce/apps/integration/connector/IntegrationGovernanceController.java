package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.apps.integration.connector.spoke.SpokeReadinessService;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@Profile("integration-api")
public class IntegrationGovernanceController {

    private final IntegrationGovernanceService governanceService;
    private final IntegrationConfigService configService;
    private final SpokeReadinessService spokeReadinessService;
    private final IntegrationLifecycleService lifecycleService;

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/landscape")
    public ResponseEntity<?> landscape(
            @RequestParam(value = "environment", required = false) String environment,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "probed", required = false) String probed,
            @RequestParam(value = "bound", required = false) String bound,
            @RequestParam(value = "authorized", required = false) String authorized,
            @RequestParam(value = "switchable", required = false) String switchable,
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "size", required = false) Integer size) {
        try {
            TransactionScopeContext.require();
            Map<String, String> filters = new LinkedHashMap<>();
            putIfPresent(filters, "q", q);
            putIfPresent(filters, "type", type);
            putIfPresent(filters, "status", status);
            putIfPresent(filters, "probed", probed);
            putIfPresent(filters, "bound", bound);
            putIfPresent(filters, "authorized", authorized);
            putIfPresent(filters, "switchable", switchable);
            putIfPresent(filters, "source", source);
            if (page != null || size != null) {
                int safePage = page == null ? 0 : page;
                int safeSize = size == null ? 20 : size;
                return ResponseEntity.ok(Result.ok(
                    governanceService.landscapePage(environment, filters, safePage, safeSize),
                    TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(
                governanceService.landscape(environment, filters), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/oms/effective")
    public ResponseEntity<?> effectiveOms() {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(
                governanceService.effectiveOms(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/adapters/{type}/effective")
    public ResponseEntity<?> effectiveAdapter(@PathVariable String type) {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(
                governanceService.effectiveAdapter(type), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view|dp:api:view")
    @GetMapping("/api/v1/integrations/adapter-interfaces/catalog")
    public ResponseEntity<?> adapterInterfaceCatalog() {
        try {
            return ResponseEntity.ok(Result.ok(
                governanceService.adapterInterfaceCatalog(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/capabilities")
    public ResponseEntity<?> capabilities() {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(governanceService.runtimeCapabilities(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/spokes")
    public ResponseEntity<?> spokes() {
        try {
            return ResponseEntity.ok(Result.ok(
                Map.of("spokes", spokeReadinessService.readiness()), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:probe")
    @PostMapping("/api/v1/integrations/connectors/{connectorId}/probe")
    public ResponseEntity<?> probeConnector(
            @PathVariable("connectorId") String connectorId,
            @RequestParam(value = "instanceId", required = false) String instanceId,
            @RequestParam(value = "environment", required = false) String environment) {
        try {
            return ResponseEntity.ok(Result.ok(
                governanceService.probeConnector(connectorId, instanceId, environment),
                TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:probe")
    @PostMapping("/api/v1/integrations/connectors/probe")
    public ResponseEntity<?> probeAll(@RequestParam(value = "environment", required = false) String environment) {
        try {
            return ResponseEntity.ok(Result.ok(governanceService.probeAll(environment), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/health/checks")
    public ResponseEntity<?> healthChecks(
            @RequestParam(value = "connectorId", required = false) String connectorId,
            @RequestParam(value = "limit", required = false) Integer limit) {
        try {
            return ResponseEntity.ok(Result.ok(
                governanceService.recentHealthChecks(connectorId, limit), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/operations")
    public ResponseEntity<?> operations(
            @RequestParam(value = "connectorId", required = false) String connectorId,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "limit", required = false) Integer limit) {
        try {
            return ResponseEntity.ok(Result.ok(
                governanceService.operations(connectorId, action, limit), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:switch")
    @PostMapping("/api/v1/integrations/oms/switch")
    public ResponseEntity<?> switchOms(@RequestBody(required = false) Map<String, Object> body) {
        try {
            String connectorId = body == null || body.get("connectorId") == null ? null : String.valueOf(body.get("connectorId"));
            String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            String instanceId = body == null || body.get("instanceId") == null ? null : String.valueOf(body.get("instanceId"));
            String environment = body == null || body.get("environment") == null ? null : String.valueOf(body.get("environment"));
            boolean acknowledgeUnprobed = body != null && parseBoolean(body.get("acknowledgeUnprobed"));
            return ResponseEntity.ok(Result.ok(
                governanceService.switchOms(connectorId, reason, IntegrationRequestContext.getActor(),
                    instanceId, environment, acknowledgeUnprobed),
                TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/oms/history")
    public ResponseEntity<?> omsSwitchHistory() {
        try {
            TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(governanceService.omsSwitchHistory(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/oms/history/page")
    public ResponseEntity<?> omsSwitchHistoryPage(
            @RequestParam(value = "connectorId", required = false) String connectorId,
            @RequestParam(value = "operator", required = false) String operator,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        try {
            Map<String, String> filters = new LinkedHashMap<>();
            putIfPresent(filters, "connectorId", connectorId);
            putIfPresent(filters, "operator", operator);
            putIfPresent(filters, "from", from);
            putIfPresent(filters, "to", to);
            return ResponseEntity.ok(Result.ok(
                governanceService.omsSwitchHistoryPage(filters, page, size), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping(value = "/api/v1/integrations/oms/history/export", produces = "text/csv")
    public ResponseEntity<?> exportOmsSwitchHistory(
            @RequestParam(value = "connectorId", required = false) String connectorId,
            @RequestParam(value = "operator", required = false) String operator,
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        try {
            Map<String, String> filters = new LinkedHashMap<>();
            putIfPresent(filters, "connectorId", connectorId);
            putIfPresent(filters, "operator", operator);
            putIfPresent(filters, "from", from);
            putIfPresent(filters, "to", to);
            byte[] csv = governanceService.exportOmsSwitchHistory(filters).getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"oms-switch-history.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv);
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/inventory/sellable")
    public ResponseEntity<?> cachedSellable(
            @RequestParam(value = "sku", required = false) String sku,
            @RequestParam(value = "channel", required = false) String channel,
            @RequestParam(value = "nodeCode", required = false) String nodeCode,
            @RequestParam(value = "sellingEntityId", required = false) String sellingEntityId) {
        try {
            if (sku == null || sku.isBlank()) {
                return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "sku is required", TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(
                governanceService.cachedSellable(sku, channel, nodeCode, sellingEntityId), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:availability")
    @PostMapping("/api/v1/inventory/availability")
    public ResponseEntity<?> availability(@RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScopeContext.require();
            if (body == null) {
                return ResponseEntity.badRequest()
                    .body(Result.error("INVALID_REQUEST", "request body is required", TraceContext.getOrCreate()));
            }
            return ResponseEntity.ok(Result.ok(governanceService.queryAvailability(body), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:config")
    @GetMapping("/api/v1/integrations/connectors/{connectorId}/config")
    public ResponseEntity<?> getConnectorConfig(@PathVariable String connectorId) {
        try {
            return ResponseEntity.ok(Result.ok(configService.getConnectorConfig(connectorId), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/api/v1/integrations/connectors/config/validate")
    public ResponseEntity<?> validateConnectorConfig(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(Result.ok(configService.validateConfig(body), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:config")
    @PostMapping("/api/v1/integrations/connectors/config/apply")
    public ResponseEntity<?> applyConnectorConfig(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(Result.ok(configService.applyConfig(body), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:lifecycle")
    @PostMapping("/api/v1/integrations/connectors/{connectorId}/lifecycle")
    public ResponseEntity<?> connectorLifecycle(@PathVariable String connectorId, @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> payload = body == null ? Map.of() : body;
            return ResponseEntity.ok(Result.ok(lifecycleService.setLifecycle(
                connectorId,
                text(payload.get("instanceId")),
                text(payload.get("environment")),
                text(payload.get("action")),
                text(payload.get("reason")),
                Boolean.TRUE.equals(payload.get("acknowledgeUnhealthy"))), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:lifecycle")
    @PostMapping("/api/v1/integrations/connectors/{connectorId}/retire")
    public ResponseEntity<?> connectorRetire(@PathVariable String connectorId, @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> payload = body == null ? Map.of() : body;
            return ResponseEntity.ok(Result.ok(lifecycleService.setRetired(connectorId, true, text(payload.get("reason"))), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:lifecycle")
    @PostMapping("/api/v1/integrations/connectors/{connectorId}/restore")
    public ResponseEntity<?> connectorRestore(@PathVariable String connectorId, @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> payload = body == null ? Map.of() : body;
            return ResponseEntity.ok(Result.ok(lifecycleService.setRetired(connectorId, false, text(payload.get("reason"))), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/api/v1/integrations/connectors/{connectorId}/lifecycle/history")
    public ResponseEntity<?> connectorLifecycleHistory(@PathVariable String connectorId,
                                                       @RequestParam(value = "limit", defaultValue = "20") int limit) {
        try {
            return ResponseEntity.ok(Result.ok(lifecycleService.history(connectorId, limit), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    @RequirePermission("ic:adapter:lifecycle")
    @PostMapping("/api/v1/integrations/connectors/lifecycle/bulk")
    public ResponseEntity<?> connectorLifecycleBulk(@RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> payload = body == null ? Map.of() : body;
            Object rawIds = payload.get("connectorIds");
            java.util.List<String> ids = new java.util.ArrayList<>();
            if (rawIds instanceof java.util.List<?> list) {
                for (Object item : list) {
                    if (item != null) ids.add(String.valueOf(item));
                }
            }
            if (ids.isEmpty()) {
                throw new DcException(com.deepcommerce.platform.error.DcErrorCode.INVALID_REQUEST, "connectorIds must be a non-empty array");
            }
            return ResponseEntity.ok(Result.ok(lifecycleService.bulk(
                ids, text(payload.get("action")), text(payload.get("reason")),
                Boolean.TRUE.equals(payload.get("acknowledgeUnhealthy"))), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return errorResponse(e);
        } catch (IllegalStateException e) {
            return scopeOrInternalError(e);
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean parseBoolean(Object value) {
        if (value instanceof Boolean b) return b;
        if (value == null) return false;
        return "true".equalsIgnoreCase(String.valueOf(value).trim());
    }

    private static void putIfPresent(Map<String, String> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value.trim());
        }
    }

    private ResponseEntity<?> errorResponse(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> scopeOrInternalError(IllegalStateException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.toLowerCase().contains("scope")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", message, TraceContext.getOrCreate()));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(Result.error("INTERNAL_ERROR", message, TraceContext.getOrCreate()));
    }
}
