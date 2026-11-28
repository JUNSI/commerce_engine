package com.deepcommerce.adapterframework.reconciliation.web;

import com.deepcommerce.adapterframework.reconciliation.application.service.ReconciliationService;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.Discrepancy;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.ReconciliationTask;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/reconciliation")
@RequiredArgsConstructor
public class ReconciliationController {
    private final ReconciliationService service;

    @GetMapping("/tasks")
    public Page<ReconciliationTask> listTasks(Pageable pageable) {
        return service.listTasks(pageable);
    }

    @PostMapping("/tasks")
    public ReconciliationTask createTask(@RequestBody Map<String, Object> request) {
        String adapterType = (String) request.get("adapterType");
        String vendor = (String) request.get("vendor");
        String bizDateStr = (String) request.get("bizDate");
        LocalDate bizDate = bizDateStr != null ? LocalDate.parse(bizDateStr) : LocalDate.now().minusDays(1);
        return service.createTask(adapterType, vendor, bizDate);
    }

    @PostMapping("/tasks/{id}/execute")
    public ReconciliationTask executeTask(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        int total = request.get("total") != null ? ((Number) request.get("total")).intValue() : 0;
        int matched = request.get("matched") != null ? ((Number) request.get("matched")).intValue() : 0;
        @SuppressWarnings("unchecked")
        List<Discrepancy> discrepancies = (List<Discrepancy>) request.get("discrepancies");
        return service.executeTask(id, total, matched, discrepancies);
    }

    @GetMapping("/tasks/{id}/discrepancies")
    public List<Discrepancy> listDiscrepancies(@PathVariable Long id) {
        return service.listDiscrepanciesByTask(id);
    }

    @GetMapping("/discrepancies/open")
    public List<Discrepancy> listOpenDiscrepancies() {
        return service.listOpenDiscrepancies();
    }

    @PostMapping("/discrepancies/{id}/resolve")
    public Discrepancy resolve(@PathVariable Long id, @RequestBody Map<String, String> request) {
        return service.resolveDiscrepancy(id, request.get("resolution"));
    }
}
