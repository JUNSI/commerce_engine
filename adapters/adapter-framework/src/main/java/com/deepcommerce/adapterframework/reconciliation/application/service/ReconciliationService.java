package com.deepcommerce.adapterframework.reconciliation.application.service;

import com.deepcommerce.adapterframework.reconciliation.domain.entity.Discrepancy;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.ReconciliationTask;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.DiscrepancyRepository;
import com.deepcommerce.adapterframework.reconciliation.domain.repository.ReconciliationTaskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReconciliationService {
    private final ReconciliationTaskRepository taskRepository;
    private final DiscrepancyRepository discrepancyRepository;

    public ReconciliationTask findTaskById(Long id) {
        return taskRepository.findById(id).orElse(null);
    }

    public Page<ReconciliationTask> listTasks(Pageable pageable) {
        return taskRepository.findAll(pageable);
    }

    public List<ReconciliationTask> findTasksByVendor(String vendor, String status) {
        return taskRepository.findByVendorAndStatus(vendor, status);
    }

    @Transactional
    public ReconciliationTask createTask(String adapterType, String vendor, LocalDate bizDate) {
        ReconciliationTask task = new ReconciliationTask();
        task.setTaskCode("REC" + System.currentTimeMillis());
        task.setAdapterType(adapterType);
        task.setVendor(vendor);
        task.setBizDate(bizDate);
        task.setStatus("PENDING");
        task.setTotalRecords(0);
        task.setMatchedRecords(0);
        task.setDiscrepancyCount(0);
        return taskRepository.save(task);
    }

    @Transactional
    public ReconciliationTask executeTask(Long taskId, int total, int matched, List<Discrepancy> discrepancies) {
        ReconciliationTask task = findTaskById(taskId);
        if (task == null) {
            log.warn("Task not found: {}", taskId);
            return null;
        }
        task.setStatus("COMPLETED");
        task.setTotalRecords(total);
        task.setMatchedRecords(matched);
        task.setDiscrepancyCount(discrepancies != null ? discrepancies.size() : 0);
        task.setResultSummary("Matched: " + matched + "/" + total);
        ReconciliationTask saved = taskRepository.save(task);
        if (discrepancies != null) {
            for (Discrepancy d : discrepancies) {
                d.setTaskId(saved.getId());
                d.setStatus("OPEN");
                discrepancyRepository.save(d);
            }
        }
        return saved;
    }

    public List<Discrepancy> listDiscrepanciesByTask(Long taskId) {
        return discrepancyRepository.findByTaskId(taskId);
    }

    public List<Discrepancy> listOpenDiscrepancies() {
        return discrepancyRepository.findByStatus("OPEN");
    }

    @Transactional
    public Discrepancy resolveDiscrepancy(Long id, String resolution) {
        Discrepancy d = discrepancyRepository.findById(id).orElse(null);
        if (d == null) return null;
        d.setStatus("RESOLVED");
        d.setResolution(resolution);
        return discrepancyRepository.save(d);
    }
}
