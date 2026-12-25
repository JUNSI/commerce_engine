package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {
    private final AuditLogRepository auditLogRepository;
    private final SensitiveDataRedactor redactor;

    @SneakyThrows
    public synchronized void record(AuditLog logEntry) {
        try {
            // Defense in depth: every audit persistence path is redacted even if callers build snapshots manually.
            logEntry.setBeforeSnapshot(redactor.redactSnapshot(logEntry.getBeforeSnapshot()));
            logEntry.setAfterSnapshot(redactor.redactSnapshot(logEntry.getAfterSnapshot()));
            UserContext ctx = UserContext.get();
            if (ctx != null) {
                if (logEntry.getTenantId() == null || logEntry.getTenantId().isBlank()) {
                    logEntry.setTenantId(ctx.getTenantId());
                }
                if (logEntry.getWorkspaceId() == null || logEntry.getWorkspaceId().isBlank()) {
                    logEntry.setWorkspaceId(ctx.getWorkspaceId());
                }
            }
            // Tamper-evident hash chain: sequence + previous hash + canonical entry digest.
            AuditLog previous = auditLogRepository.findTopByOrderByIdDesc().orElse(null);
            logEntry.setSequenceNo(previous == null || previous.getSequenceNo() == null
                ? 1L : previous.getSequenceNo() + 1);
            logEntry.setPrevHash(previous == null ? "GENESIS" : previous.getEntryHash());
            logEntry.setRecordedAt(LocalDateTime.now());
            logEntry.setEntryHash(hashEntry(logEntry));
            auditLogRepository.save(logEntry);
        } catch (Exception e) {
            log.error("Failed to save audit log: {}", e.getMessage());
        }
    }

    public Map<String, Object> verifyChain() {
        List<AuditLog> rows = auditLogRepository.findAllByOrderByIdAsc();
        String expectedPrev = "GENESIS";
        long checked = 0;
        for (AuditLog row : rows) {
            if (row.getEntryHash() == null) continue; // legacy rows before hash chain
            checked++;
            if (row.getPrevHash() != null && !expectedPrev.equals(row.getPrevHash())) {
                return Map.of("valid", false, "checked", checked, "brokenAtId", row.getId(),
                    "reason", "PREV_HASH_MISMATCH");
            }
            String recomputed = hashEntry(row);
            if (!recomputed.equals(row.getEntryHash())) {
                return Map.of("valid", false, "checked", checked, "brokenAtId", row.getId(),
                    "reason", "ENTRY_HASH_MISMATCH");
            }
            expectedPrev = row.getEntryHash();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", true);
        out.put("checked", checked);
        out.put("totalRows", rows.size());
        out.put("tailHash", expectedPrev);
        out.put("algorithm", "SHA-256 chain");
        return out;
    }

    private static String hashEntry(AuditLog a) {
        String canonical = String.join("|",
            String.valueOf(a.getSequenceNo()),
            String.valueOf(a.getPrevHash()),
            String.valueOf(a.getRecordedAt()),
            String.valueOf(a.getEntityType()),
            String.valueOf(a.getEntityId()),
            String.valueOf(a.getAction()),
            String.valueOf(a.getOperator()),
            String.valueOf(a.getOperatorId()),
            String.valueOf(a.getResult()),
            String.valueOf(a.getTenantId()),
            String.valueOf(a.getWorkspaceId()),
            String.valueOf(a.getTraceId()),
            String.valueOf(a.getBeforeSnapshot()),
            String.valueOf(a.getAfterSnapshot()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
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
        return search(entityType, entityId, operator, action, result, startDate, endDate, null, null, pageable);
    }

    /**
     * Tenant/workspace scoped audit search. Legacy rows without scope remain visible only when no
     * tenant scope is requested; scoped callers see their own scope plus legacy unscoped rows.
     */
    public Page<AuditLog> search(String entityType, String entityId, String operator, String action,
                                 String result, LocalDateTime startDate, LocalDateTime endDate,
                                 String tenantId, String workspaceId, Pageable pageable) {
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
            if (tenantId != null && !tenantId.isBlank()) {
                predicates.add(cb.or(cb.equal(root.get("tenantId"), tenantId.trim()),
                        cb.isNull(root.get("tenantId"))));
            }
            if (workspaceId != null && !workspaceId.isBlank()) {
                predicates.add(cb.or(cb.equal(root.get("workspaceId"), workspaceId.trim()),
                        cb.isNull(root.get("workspaceId"))));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(new Predicate[0]));
        };
        return auditLogRepository.findAll(spec, pageable);
    }
}
