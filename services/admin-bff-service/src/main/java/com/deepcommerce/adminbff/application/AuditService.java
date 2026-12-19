package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {
    private final AuditLogRepository auditLogRepository;
    private final SensitiveDataRedactor redactor;

    @SneakyThrows
    public void record(AuditLog logEntry) {
        try {
            // Defense in depth: every audit persistence path is redacted even if callers build snapshots manually.
            logEntry.setBeforeSnapshot(redactor.redactSnapshot(logEntry.getBeforeSnapshot()));
            logEntry.setAfterSnapshot(redactor.redactSnapshot(logEntry.getAfterSnapshot()));
            auditLogRepository.save(logEntry);
        } catch (Exception e) {
            log.error("Failed to save audit log: {}", e.getMessage());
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

    /**
     * Combined filtering across entity/operator/action/result/date range. All filters are optional
     * and combined with AND; no synthetic UNKNOWN/- fallback is used.
     */
    public Page<AuditLog> search(String entityType, String entityId, String operator, String action,
                                 String result, LocalDateTime startDate, LocalDateTime endDate,
                                 Pageable pageable) {
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (entityType != null && !entityType.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("entityType")), entityType.trim().toUpperCase(Locale.ROOT)));
            }
            if (entityId != null && !entityId.isBlank()) {
                predicates.add(cb.equal(root.get("entityId"), entityId.trim()));
            }
            if (operator != null && !operator.isBlank()) {
                String pattern = "%" + operator.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("operator")), pattern));
            }
            if (action != null && !action.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("action")), action.trim().toUpperCase(Locale.ROOT)));
            }
            if (result != null && !result.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("result")), result.trim().toUpperCase(Locale.ROOT)));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), endDate));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(new Predicate[0]));
        };
        return auditLogRepository.findAll(spec, pageable);
    }
}
