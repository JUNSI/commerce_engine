package com.deepcommerce.apps.management.consent;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ConsentLedgerService {

    private static final List<String> STATUSES = List.of("GRANTED", "WITHDRAWN");

    private final ConsentRecordRepository repository;
    private final ConsentPropagationEventRepository propagationRepository;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Transactional
    public Map<String, Object> upsert(String subject, String channel, String recipient,
                                      String purpose, String status, String policyVersion, String evidence) {
        TransactionScope scope = requireScope();
        String normalizedChannel = trimUpper(channel);
        String normalizedRecipient = trimToNull(recipient);
        String normalizedPurpose = trimUpper(purpose == null ? "NOTIFICATION" : purpose);
        String normalizedStatus = trimUpper(status == null ? "GRANTED" : status);
        if (normalizedChannel == null || normalizedRecipient == null || normalizedPurpose == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "channel, recipient and purpose are required");
        }
        if (!STATUSES.contains(normalizedStatus)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "status must be GRANTED or WITHDRAWN");
        }
        String normalizedSubject = trimToNull(subject);
        if (normalizedSubject == null) normalizedSubject = "recipient:" + normalizedRecipient;
        ConsentRecord record = repository
            .findByTenantIdAndSubjectAndChannelAndRecipientAndPurpose(scope.getTenantId(), normalizedSubject,
                normalizedChannel, normalizedRecipient, normalizedPurpose)
            .orElseGet(ConsentRecord::new);
        boolean created = record.getId() == null;
        record.setTenantId(scope.getTenantId());
        record.setMaisonId(trimToNull(scope.getMaisonId()));
        record.setSubject(normalizedSubject);
        record.setChannel(normalizedChannel);
        record.setRecipient(normalizedRecipient);
        record.setPurpose(normalizedPurpose);
        record.setStatus(normalizedStatus);
        record.setPolicyVersion(trimToNull(policyVersion));
        record.setEvidence(trimToNull(evidence));
        record.setUpdatedBy(VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system"));
        record.setEffectiveAt(LocalDateTime.now());
        ConsentRecord saved = repository.save(record);
        recordPropagation(scope.getTenantId(), normalizedSubject, normalizedChannel, normalizedRecipient,
            normalizedPurpose, normalizedStatus);
        audit(scope.getTenantId(), normalizedSubject, normalizedStatus, normalizedChannel,
            normalizedPurpose + ":" + normalizedRecipient);
        Map<String, Object> view = view(saved);
        view.put("outcome", created ? "CREATED" : "UPDATED");
        return view;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String subject, String channel, String recipient, String purpose) {
        TransactionScope scope = requireScope();
        List<ConsentRecord> rows;
        if (subject != null && !subject.isBlank()) {
            rows = repository.findByTenantIdAndSubjectOrderByUpdatedAtDesc(scope.getTenantId(), subject.trim());
        } else {
            rows = repository.findByTenantIdOrderByUpdatedAtDesc(scope.getTenantId());
        }
        String ch = trimUpper(channel);
        String rec = trimToNull(recipient);
        String p = trimUpper(purpose);
        return rows.stream()
            .filter(r -> ch == null || ch.equals(r.getChannel()))
            .filter(r -> rec == null || rec.equals(r.getRecipient()))
            .filter(r -> p == null || p.equals(r.getPurpose()))
            .map(this::view)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> propagation(String subject) {
        TransactionScope scope = requireScope();
        List<ConsentPropagationEvent> rows = subject == null || subject.isBlank()
            ? propagationRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId())
            : propagationRepository.findByTenantIdAndSubjectOrderByCreatedAtDesc(scope.getTenantId(), subject.trim());
        return rows.stream().map(this::propagationView).toList();
    }

    private void recordPropagation(String tenantId, String subject, String channel, String recipient,
                                   String purpose, String status) {
        try {
            for (String target : List.of("NOTIFICATION", "CRM", "SOCIAL")) {
                ConsentPropagationEvent event = new ConsentPropagationEvent();
                event.setTenantId(tenantId);
                event.setSubject(subject);
                event.setChannel(channel);
                event.setRecipient(recipient);
                event.setPurpose(purpose);
                event.setConsentStatus(status);
                event.setTarget(target);
                if ("NOTIFICATION".equals(target)) {
                    event.setOutcome("WITHDRAWN".equals(status) ? "ENFORCED_BLOCK" : "ENFORCED_ALLOW");
                    event.setDetail("Notification send path evaluates consent ledger before delivery");
                } else if ("CRM".equals(target)) {
                    event.setOutcome("SYNC_QUEUED");
                    event.setDetail("Consent change queued for CRM projection sync");
                } else {
                    event.setOutcome("WITHDRAWN".equals(status) ? "ENFORCED_PROFILE_BLOCK" : "ENFORCED_ALLOW");
                    event.setDetail("Social profile sync requires active profile consent");
                }
                event.setDetail(event.getDetail() + " [trace="
                    + com.deepcommerce.platform.trace.TraceContext.getTraceId().orElse("n/a") + "]");
                propagationRepository.save(event);
            }
        } catch (Exception ignored) {
            // consent record itself is authoritative; propagation trace is best effort
        }
    }

    private Map<String, Object> propagationView(ConsentPropagationEvent e) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", e.getId());
        v.put("tenantId", e.getTenantId());
        v.put("subject", e.getSubject());
        v.put("channel", e.getChannel());
        v.put("recipient", e.getRecipient());
        v.put("purpose", e.getPurpose());
        v.put("consentStatus", e.getConsentStatus());
        v.put("target", e.getTarget());
        v.put("outcome", e.getOutcome());
        v.put("detail", e.getDetail());
        v.put("createdAt", e.getCreatedAt());
        return v;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> check(String channel, String recipient, String purpose) {
        TransactionScope scope = requireScope();
        String ch = trimUpper(channel);
        String rec = trimToNull(recipient);
        String p = trimUpper(purpose == null ? "NOTIFICATION" : purpose);
        boolean withdrawn = isWithdrawnInternal(scope.getTenantId(), ch, rec, p);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", scope.getTenantId());
        out.put("channel", ch);
        out.put("recipient", rec);
        out.put("purpose", p);
        out.put("withdrawn", withdrawn);
        out.put("allowed", !withdrawn);
        return out;
    }

    public boolean isWithdrawn(String tenantId, String channel, String recipient, String purpose) {
        if (tenantId == null || tenantId.isBlank()) return false;
        return isWithdrawnInternal(tenantId, trimUpper(channel), trimToNull(recipient),
            trimUpper(purpose == null ? "NOTIFICATION" : purpose));
    }

    private boolean isWithdrawnInternal(String tenantId, String channel, String recipient, String purpose) {
        if (channel == null || recipient == null || purpose == null) return false;
        List<ConsentRecord> rows = repository
            .findByTenantIdAndRecipientAndChannelAndPurpose(tenantId, recipient, channel, purpose);
        return rows.stream().anyMatch(r -> "WITHDRAWN".equalsIgnoreCase(r.getStatus()));
    }

    private Map<String, Object> view(ConsentRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("tenantId", r.getTenantId());
        v.put("maisonId", r.getMaisonId());
        v.put("subject", r.getSubject());
        v.put("channel", r.getChannel());
        v.put("recipient", r.getRecipient());
        v.put("purpose", r.getPurpose());
        v.put("status", r.getStatus());
        v.put("policyVersion", r.getPolicyVersion());
        v.put("evidence", r.getEvidence());
        v.put("updatedBy", r.getUpdatedBy());
        v.put("effectiveAt", r.getEffectiveAt());
        v.put("updatedAt", r.getUpdatedAt());
        return v;
    }

    private TransactionScope requireScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage customer consent");
        }
        return scope;
    }

    private void audit(String tenantId, String subject, String action, String channel, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(tenantId, "management-runtime", "CONSENT_" + action,
                "CONSENT", subject, "SUCCESS", "channel=" + channel + ";" + detail, null);
        } catch (Exception ignored) {
            // consent persistence remains authoritative
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String s = value.trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimUpper(String value) {
        String s = trimToNull(value);
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }
}
