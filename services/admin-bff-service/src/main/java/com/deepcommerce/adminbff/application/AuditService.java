package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {
    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    public void record(AuditLog logEntry) {
        try {
            auditLogRepository.save(logEntry);
        } catch (Exception e) {
            log.error("Failed to save audit log ({})", e.getClass().getSimpleName());
        }
    }

    public void recordAction(String entityType, String entityId, String action, String operator, String result, String beforeSnapshot, String afterSnapshot) {
        AuditLog logEntry = new AuditLog();
        logEntry.setEntityType(entityType);
        logEntry.setEntityId(entityId);
        logEntry.setAction(action);
        logEntry.setOperator(operator);
        logEntry.setResult(result);
        logEntry.setBeforeSnapshot(beforeSnapshot);
        logEntry.setAfterSnapshot(afterSnapshot);
        record(logEntry);
    }

    public void recordAction(String entityType, String entityId, String action, String operator, String result) {
        recordAction(entityType, entityId, action, operator, result, null, null);
    }

    public Page<AuditLog> findByEntity(String entityType, String entityId, Pageable pageable) {
        return auditLogRepository.findByEntityTypeAndEntityId(entityType, entityId, pageable);
    }

    public Page<AuditLog> findByOperator(String operator, Pageable pageable) {
        return auditLogRepository.findByOperator(operator, pageable);
    }

    public List<AuditLog> findByEntityId(String entityType, String entityId) {
        return auditLogRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(entityType, entityId);
    }

    public Page<AuditLog> findByTimeRange(LocalDateTime start, LocalDateTime end, Pageable pageable) {
        return auditLogRepository.findByCreatedAtBetween(start, end, pageable);
    }
}
