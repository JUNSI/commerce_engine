package com.deepcommerce.saga.adapter.web;

import com.deepcommerce.saga.application.SagaApiException;
import com.deepcommerce.saga.application.SagaDefinitionGovernanceService;
import com.deepcommerce.saga.application.SagaDefinitionRegistry;
import com.deepcommerce.saga.application.SagaEngine;
import com.deepcommerce.saga.application.SagaOperatorResolver;
import com.deepcommerce.saga.application.SagaQueryService;
import com.deepcommerce.saga.application.dto.SagaDryRunRequest;
import com.deepcommerce.saga.application.dto.SagaDryRunResponse;
import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.application.dto.SagaTimelineResponse;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/sagas")
@RequiredArgsConstructor
public class SagaController {
    private final SagaEngine sagaEngine;
    private final SagaQueryService sagaQueryService;
    private final SagaDefinitionRegistry definitionRegistry;
    private final SagaDefinitionGovernanceService governanceService;
    private final SagaOperatorResolver operatorResolver;

    @PostMapping
    public Result<Map<String, Object>> startSaga(@RequestBody SagaStartRequest request) {
        SagaInstance instance = sagaEngine.startSaga(request);
        return Result.ok(Map.of(
                "sagaId", instance.getId(),
                "sagaKey", instance.getSagaKey(),
                "type", instance.getSagaType(),
                "status", instance.getStatus(),
                "dryRun", instance.getDryRun()
        ), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<SagaInstance> getSaga(@PathVariable Long id) {
        return Result.ok(sagaQueryService.getSaga(id), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/steps")
    public Result<List<SagaStep>> getSteps(@PathVariable Long id) {
        return Result.ok(sagaQueryService.getSteps(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/compensate")
    public Result<String> compensateSaga(@PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        String reason = body != null ? (String) body.getOrDefault("reason", "manual") : "manual";
        Integer stepIndex = body != null ? (Integer) body.get("stepIndex") : null;
        sagaEngine.compensateSaga(id, reason, stepIndex);
        return Result.ok("compensating", TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/pause")
    public Result<String> pauseSaga(@PathVariable Long id) {
        sagaEngine.pauseSaga(id);
        return Result.ok("paused", TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/resume")
    public Result<String> resumeSaga(@PathVariable Long id) {
        sagaEngine.resumeSaga(id);
        return Result.ok("resumed", TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/timeline")
    public Result<SagaTimelineResponse> getTimeline(@PathVariable Long id) {
        return Result.ok(sagaQueryService.buildTimeline(id), TraceContext.getOrCreate());
    }

    @PostMapping("/dry-run")
    public Result<SagaDryRunResponse> dryRun(@RequestBody SagaDryRunRequest request) {
        SagaDryRunResponse response = sagaQueryService.dryRun(request.getType(), request.getPayload());
        return Result.ok(response, TraceContext.getOrCreate());
    }

    @GetMapping("/types")
    public Result<List<String>> listTypes() {
        return Result.ok(definitionRegistry.listTypes(), TraceContext.getOrCreate());
    }

    @GetMapping("/health")
    public Result<String> health() {
        return Result.ok("UP", TraceContext.getOrCreate());
    }

    // ============================================
    // Saga Definition Governance (Admin Console)
    // ============================================

    @GetMapping("/definitions")
    public Result<List<Map<String, Object>>> listDefinitions() {
        return Result.ok(governanceService.listDefinitions(), TraceContext.getOrCreate());
    }

    @GetMapping("/definitions/{type}")
    public Result<Map<String, Object>> getDefinition(@PathVariable String type) {
        return Result.ok(governanceService.getDefinition(type), TraceContext.getOrCreate());
    }

    @GetMapping("/definitions/{type}/versions")
    public Result<List<Map<String, Object>>> listDefinitionVersions(@PathVariable String type) {
        return Result.ok(governanceService.listVersions(type), TraceContext.getOrCreate());
    }

    @GetMapping("/definitions/{type}/impact")
    public Result<Map<String, Object>> definitionImpact(@PathVariable String type) {
        return Result.ok(governanceService.impact(type), TraceContext.getOrCreate());
    }

    /**
     * Save creates a new immutable DRAFT version snapshot. It never updates the live
     * runtime registry or the ACTIVE saga_definitions snapshot.
     */
    @PostMapping("/definitions/{type}")
    public Result<Map<String, Object>> saveDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String yamlContent = firstString(payload, "yaml", "yamlContent");
        if (yamlContent == null || yamlContent.isBlank()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("errorCode", "VALIDATION_FAILED");
            details.put("valid", false);
            details.put("errors", List.of(Map.of(
                "field", "yaml", "code", "REQUIRED", "message", "yaml content is required")));
            throw SagaApiException.badRequest("yaml content is required", details);
        }
        String actor = operatorResolver.resolve(request, payload);
        Map<String, Object> result = governanceService.saveDraft(type, yamlContent, payload, actor);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/validate")
    public Result<Map<String, Object>> validateDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String yamlContent = firstString(payload, "yaml", "yamlContent");
        String actor = operatorResolver.resolve(request, payload);
        if (yamlContent != null && !yamlContent.isBlank()) {
            return Result.ok(governanceService.validatePreview(type, yamlContent, payload), TraceContext.getOrCreate());
        }
        Integer version = versionNumber(payload, "version");
        return Result.ok(governanceService.validateVersion(type, version, actor), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/dry-run")
    public Result<Map<String, Object>> dryRunDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        Integer version = versionNumber(payload, "version");
        Map<String, Object> dryRunPayload = mapValue(payload, "payload");
        return Result.ok(governanceService.dryRun(type, version, dryRunPayload), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/approve")
    public Result<Map<String, Object>> approveDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String actor = operatorResolver.resolve(request, payload);
        String comment = firstString(payload, "comment", "reason");
        return Result.ok(governanceService.approve(type, versionNumber(payload, "version"), actor, comment),
            TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/prepare")
    public Result<Map<String, Object>> prepareDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String actor = operatorResolver.resolve(request, payload);
        Integer version = versionNumber(payload, "version");
        Map<String, Object> dryRunPayload = mapValue(payload, "payload");
        return Result.ok(governanceService.prepare(type, version, actor, dryRunPayload), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/activate")
    public Result<Map<String, Object>> activateDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String actor = operatorResolver.resolve(request, payload);
        Integer version = versionNumber(payload, "version");
        return Result.ok(governanceService.activate(type, version, actor), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/rollback")
    public Result<Map<String, Object>> rollbackDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String actor = operatorResolver.resolve(request, payload);
        Integer targetVersion = versionNumber(payload, "targetVersion", "rollbackToVersion", "version");
        return Result.ok(governanceService.rollback(type, targetVersion, actor), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}/discard")
    public Result<Map<String, Object>> discardDraft(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        String actor = operatorResolver.resolve(request, payload);
        Integer version = versionNumber(payload, "version");
        String reason = firstString(payload, "reason", "comment");
        return Result.ok(governanceService.discardDraft(type, version, actor, reason), TraceContext.getOrCreate());
    }

    /**
     * Safely deactivate/delete a definition: refuses with 409 when active instances exist,
     * and restores the previous active version or classpath baseline instead of removing
     * the runtime definition.
     */
    @DeleteMapping("/definitions/{type}")
    public Result<Map<String, Object>> deleteDefinition(
            @PathVariable String type,
            HttpServletRequest request) {
        String actor = operatorResolver.resolve(request, null);
        return Result.ok(governanceService.deactivate(type, actor), TraceContext.getOrCreate());
    }

    @ExceptionHandler(SagaApiException.class)
    public ResponseEntity<Map<String, Object>> handleSagaApiException(SagaApiException e) {
        Object data = e.getDetails() == null || e.getDetails().isEmpty() ? null : e.getDetails();
        return errorResponse(e.getStatus(), e.getCode(), e.getMessage(), data);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> handleDataAccessException(DataAccessException e) {
        log.error("Saga definition persistence failure", e);
        return errorResponse(HttpStatus.SERVICE_UNAVAILABLE, "503",
            "Saga definition store is unavailable: " + rootMessage(e), null);
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody(
            org.springframework.http.converter.HttpMessageNotReadableException e) {
        return errorResponse(HttpStatus.BAD_REQUEST, "400", "Malformed request body: " + rootMessage(e), null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException e) {
        return errorResponse(HttpStatus.BAD_REQUEST, "400", e.getMessage(), null);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalState(IllegalStateException e) {
        return errorResponse(HttpStatus.CONFLICT, "409", e.getMessage(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception e) {
        log.error("Unhandled saga orchestrator error", e);
        return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "500",
            "Saga orchestrator operation failed: " + rootMessage(e), null);
    }

    private ResponseEntity<Map<String, Object>> errorResponse(HttpStatus status, String code,
                                                             String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        if (data != null) body.put("data", data);
        body.put("traceId", TraceContext.getOrCreate());
        body.put("timestamp", System.currentTimeMillis());
        return ResponseEntity.status(status).body(body);
    }

    private String firstString(Map<String, Object> body, String... keys) {
        if (body == null) return null;
        for (String key : keys) {
            Object value = body.get(key);
            if (value instanceof String text) {
                if (key.equals("yaml") || key.equals("yamlContent")) return text;
                if (!text.isBlank()) return text.trim();
            }
        }
        return null;
    }

    private Integer versionNumber(Map<String, Object> body, String... keys) {
        if (body == null) return null;
        for (String key : keys) {
            Object value = body.get(key);
            if (value instanceof Number number) return number.intValue();
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Integer.parseInt(text.trim());
                } catch (NumberFormatException ignored) {
                    // Non-numeric version metadata is not a governance version number.
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Map<String, Object> body, String key) {
        if (body == null) return Map.of();
        Object value = body.get(key);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(String.valueOf(k), v));
            return result;
        }
        return Map.of();
    }

    private String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
    }
}
