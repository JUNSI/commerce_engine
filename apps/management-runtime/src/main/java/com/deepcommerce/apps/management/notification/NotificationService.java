package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * R2.4 notification capability embedded in the management runtime.
 *
 * <p>Fail-closed gating:</p>
 * <ul>
 *   <li>{@code ce.notification.enabled=false} (default) → sending is forbidden.</li>
 *   <li>enabled but {@code ce.notification.endpoint} unset → DEPENDENCY_UNAVAILABLE.</li>
 *   <li>fully configured → only a {@code PENDING} ledger record is written. Real provider
 *       delivery stays deferred until provider credentials are wired; a {@code SENT}
 *       status is never synthesized.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    public static final String STATUS_PENDING = "PENDING";

    @Data
    public static class SendRequest {
        private String channel;
        private String recipient;
        private String subject;
        private String content;
        private String referenceNo;
    }

    private final NotificationRecordRepository notificationRecordRepository;

    @Value("${ce.notification.enabled:false}")
    private boolean enabled;

    @Value("${ce.notification.endpoint:}")
    private String endpoint;

    public Map<String, Object> send(SendRequest request) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "notification module disabled");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Notification request is required");
        }
        String channel = trimToNull(request.getChannel());
        String recipient = trimToNull(request.getRecipient());
        if (channel == null || recipient == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Notification channel and recipient are required");
        }
        if (endpoint == null || endpoint.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Notification provider endpoint is not configured (ce.notification.endpoint); refusing to send");
        }
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        if ("group".equalsIgnoreCase(tenantId)) {
            tenantId = null;
        }
        NotificationRecord record = new NotificationRecord();
        record.setNotificationNo("NTF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        record.setTenantId(tenantId);
        record.setMaisonId(scope == null ? null : trimToNull(scope.getMaisonId()));
        record.setChannel(channel.toUpperCase(Locale.ROOT));
        record.setRecipient(recipient);
        record.setSubject(trimToNull(request.getSubject()));
        record.setContent(request.getContent());
        record.setReferenceNo(trimToNull(request.getReferenceNo()));
        record.setStatus(STATUS_PENDING);
        record.setCreatedBy(VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system"));
        NotificationRecord saved = notificationRecordRepository.save(record);
        log.info("Notification {} recorded as PENDING (channel={}, tenant={}); provider delivery deferred",
            saved.getNotificationNo(), saved.getChannel(), saved.getTenantId());
        return toView(saved);
    }

    public PageResult<Map<String, Object>> page(int page, int size) {
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? null : trimToNull(scope.getTenantId());
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200),
            Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<NotificationRecord> records = tenantId == null || "group".equalsIgnoreCase(tenantId)
            ? notificationRecordRepository.findAllBy(pageable)
            : notificationRecordRepository.findByTenantId(tenantId, pageable);
        return PageResult.of(records.map(this::toView));
    }

    private Map<String, Object> toView(NotificationRecord record) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", record.getId());
        view.put("notificationNo", record.getNotificationNo());
        view.put("tenantId", record.getTenantId());
        view.put("maisonId", record.getMaisonId());
        view.put("channel", record.getChannel());
        view.put("recipient", record.getRecipient());
        view.put("subject", record.getSubject());
        view.put("content", record.getContent());
        view.put("referenceNo", record.getReferenceNo());
        view.put("status", record.getStatus());
        view.put("failureReason", record.getFailureReason());
        view.put("providerReference", record.getProviderReference());
        view.put("createdBy", record.getCreatedBy());
        view.put("createdAt", record.getCreatedAt());
        view.put("updatedAt", record.getUpdatedAt());
        return view;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
