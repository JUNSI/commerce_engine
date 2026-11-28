package com.deepcommerce.saga.adapter.web;

import com.deepcommerce.saga.application.SagaDefinitionRegistry;
import com.deepcommerce.saga.application.SagaEngine;
import com.deepcommerce.saga.application.SagaQueryService;
import com.deepcommerce.saga.application.dto.SagaDryRunRequest;
import com.deepcommerce.saga.application.dto.SagaDryRunResponse;
import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.application.dto.SagaTimelineResponse;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/sagas")
@RequiredArgsConstructor
public class SagaController {
    private final SagaEngine sagaEngine;
    private final SagaQueryService sagaQueryService;
    private final SagaDefinitionRegistry definitionRegistry;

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
    // Saga Definition Management (Admin Console)
    // ============================================

    @GetMapping("/definitions")
    public Result<List<Map<String, Object>>> listDefinitions() {
        return Result.ok(definitionRegistry.listDefinitions(), TraceContext.getOrCreate());
    }

    @GetMapping("/definitions/{type}")
    public Result<Map<String, Object>> getDefinition(@PathVariable String type) {
        SagaDefinitionEntity entity = definitionRegistry.getDbDefinition(type)
                .orElseThrow(() -> new IllegalArgumentException("Saga definition not found: " + type));
        return Result.ok(Map.of(
                "id", entity.getId(),
                "sagaType", entity.getSagaType(),
                "sagaName", entity.getSagaName() != null ? entity.getSagaName() : entity.getSagaType(),
                "description", entity.getDescription() != null ? entity.getDescription() : "",
                "version", entity.getVersion(),
                "active", entity.getActive(),
                "yamlContent", entity.getYamlContent(),
                "createdAt", entity.getCreatedAt(),
                "updatedAt", entity.getUpdatedAt()
        ), TraceContext.getOrCreate());
    }

    @PostMapping("/definitions/{type}")
    public Result<Map<String, Object>> saveDefinition(
            @PathVariable String type,
            @RequestBody Map<String, Object> body) {
        String yamlContent = (String) body.get("yaml");
        if (yamlContent == null || yamlContent.isBlank()) {
            throw new IllegalArgumentException("yaml content is required");
        }
        String user = (String) body.getOrDefault("user", "system");
        definitionRegistry.saveDefinition(type, yamlContent, user);
        return Result.ok(Map.of(
                "sagaType", type,
                "status", "saved"
        ), TraceContext.getOrCreate());
    }

    @DeleteMapping("/definitions/{type}")
    public Result<Map<String, String>> deleteDefinition(@PathVariable String type) {
        definitionRegistry.deleteDefinition(type);
        return Result.ok(Map.of("sagaType", type, "status", "deleted"), TraceContext.getOrCreate());
    }
}
