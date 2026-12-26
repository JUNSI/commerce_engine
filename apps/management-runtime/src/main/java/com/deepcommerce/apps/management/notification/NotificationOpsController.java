package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * B-10 notification operations API: failed delivery queue, retry, preference summary and
 * safe (masked) recipient view. Real provider state only; never fabricates delivery.
 */
@RestController
@RequestMapping("/api/v1/notifications/ops")
@RequiredArgsConstructor
public class NotificationOpsController {

    private final NotificationService notificationService;
    private final NotificationRecordRepository recordRepository;
    private final NotificationPreferenceRepository preferenceRepository;

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        String tenantId = requireTenant();
        Map<String, Object> out = new LinkedHashMap<>();
        List<NotificationRecord> failed = recordRepository
            .findByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, NotificationService.STATUS_FAILED);
        out.put("tenantId", tenantId);
        out.put("failedCount", failed.size());
        out.put("sentCount", recordRepository.countByTenantIdAndStatus(tenantId, NotificationService.STATUS_SENT));
        out.put("pendingCount", recordRepository.countByTenantIdAndStatus(tenantId, NotificationService.STATUS_PENDING));
        out.put("preferenceCount", preferenceRepository.findByTenantIdOrderByChannelAscRecipientAsc(tenantId).size());
        out.put("failed", failed.stream().limit(100).map(this::maskedView).toList());
        out.put("generatedAt", LocalDateTime.now());
        return Result.ok(out, TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping("/failed")
    public Result<List<Map<String, Object>>> failed() {
        String tenantId = requireTenant();
        List<Map<String, Object>> rows = recordRepository
            .findByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, NotificationService.STATUS_FAILED)
            .stream().map(this::maskedView).toList();
        return Result.ok(rows, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/retry/{notificationNo}")
    public Result<Map<String, Object>> retry(@PathVariable String notificationNo) {
        return Result.ok(notificationService.retry(notificationNo), TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping("/preferences")
    public Result<List<Map<String, Object>>> preferences() {
        return Result.ok(notificationService.preferences(), TraceContext.getOrCreate());
    }

    private Map<String, Object> maskedView(NotificationRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("notificationNo", r.getNotificationNo());
        v.put("channel", r.getChannel());
        v.put("recipientMasked", maskRecipient(r.getRecipient()));
        v.put("subject", r.getSubject());
        v.put("status", r.getStatus());
        v.put("providerStatus", r.getProviderStatus());
        v.put("attempts", r.getAttempts());
        v.put("failureReason", r.getFailureReason());
        v.put("referenceNo", r.getReferenceNo());
        v.put("createdAt", r.getCreatedAt());
        v.put("updatedAt", r.getUpdatedAt());
        v.put("deliveredAt", r.getDeliveredAt());
        return v;
    }

    private static String maskRecipient(String recipient) {
        if (recipient == null || recipient.isBlank()) return null;
        String r = recipient.trim();
        if (r.contains("@")) {
            int at = r.indexOf('@');
            return (at <= 1 ? "*" : r.charAt(0) + "***") + r.substring(at);
        }
        if (r.length() <= 4) return "****";
        return r.substring(0, 3) + "****" + r.substring(r.length() - 2);
    }

    private String requireTenant() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot access notification operations");
        }
        return scope.getTenantId();
    }
}
