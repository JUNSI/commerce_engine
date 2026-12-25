package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Versioned notification template governance: DRAFT -> APPROVED -> ACTIVE -> RETIRED
 * with maker-checker approval/activation and tenant/Maison/channel/locale scoping.
 */
@Service
@RequiredArgsConstructor
public class NotificationTemplateService {

    private final NotificationTemplateRepository repository;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Transactional
    public Map<String, Object> createDraft(Map<String, Object> body) {
        TransactionScope scope = requireScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "template body is required");
        String code = requireText(body.get("templateCode"), "templateCode").toUpperCase(Locale.ROOT);
        String channel = requireText(body.get("channel"), "channel").toUpperCase(Locale.ROOT);
        String locale = firstNonBlank(text(body.get("locale")), "zh-CN");
        String content = requireText(body.get("contentTemplate"), "contentTemplate");
        String subject = trimToNull(text(body.get("subjectTemplate")));
        if (code.length() > 64 || channel.length() > 32 || locale.length() > 16 || content.length() > 8000
            || (subject != null && subject.length() > 512)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "template field length exceeds limit");
        }
        String maison = effectiveMaison(scope);
        List<NotificationTemplate> versions = repository
            .findByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleOrderByVersionNoDesc(
                scope.getTenantId(), maison, code, channel, locale);
        int nextVersion = versions.isEmpty() ? 1 : Math.max(1, versions.get(0).getVersionNo() + 1);
        NotificationTemplate template = new NotificationTemplate();
        template.setTenantId(scope.getTenantId());
        template.setMaisonId(maison);
        template.setTemplateCode(code);
        template.setChannel(channel);
        template.setLocale(locale);
        template.setVersionNo(nextVersion);
        template.setSubjectTemplate(subject);
        template.setContentTemplate(content);
        template.setStatus("DRAFT");
        template.setCreatedBy(actor());
        NotificationTemplate saved = repository.save(template);
        audit(scope, "NOTIFICATION_TEMPLATE_DRAFT", code + ":v" + nextVersion, "SUCCESS", null);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> approve(Long id) {
        NotificationTemplate template = require(id);
        if (!"DRAFT".equals(template.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only DRAFT template can be approved; current status " + template.getStatus());
        }
        String actor = actor();
        if (actor.equalsIgnoreCase(template.getCreatedBy())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Maker-checker required: template creator cannot approve the same version");
        }
        template.setStatus("APPROVED");
        template.setApprovedBy(actor);
        template.setApprovedAt(LocalDateTime.now());
        NotificationTemplate saved = repository.save(template);
        audit(scopeOf(saved), "NOTIFICATION_TEMPLATE_APPROVED", saved.getTemplateCode() + ":v" + saved.getVersionNo(), "SUCCESS", null);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> activate(Long id) {
        NotificationTemplate template = require(id);
        if (!List.of("APPROVED", "RETIRED").contains(template.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only APPROVED or RETIRED template can be activated; current status " + template.getStatus());
        }
        repository.findFirstByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleAndStatus(
                template.getTenantId(), template.getMaisonId(), template.getTemplateCode(),
                template.getChannel(), template.getLocale(), "ACTIVE")
            .ifPresent(current -> {
                if (!current.getId().equals(template.getId())) {
                    current.setStatus("RETIRED");
                    current.setRetiredAt(LocalDateTime.now());
                    repository.save(current);
                }
            });
        template.setStatus("ACTIVE");
        template.setActivatedBy(actor());
        template.setActivatedAt(LocalDateTime.now());
        template.setRetiredAt(null);
        NotificationTemplate saved = repository.save(template);
        audit(scopeOf(saved), "NOTIFICATION_TEMPLATE_ACTIVATED", saved.getTemplateCode() + ":v" + saved.getVersionNo(), "SUCCESS", null);
        return view(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String templateCode) {
        TransactionScope scope = requireScope();
        String code = trimUpper(templateCode);
        return repository.findByTenantIdAndMaisonIdOrderByTemplateCodeAscChannelAscLocaleAscVersionNoDesc(
                scope.getTenantId(), effectiveMaison(scope)).stream()
            .filter(t -> code == null || code.equals(t.getTemplateCode()))
            .map(this::view)
            .toList();
    }

    @Transactional(readOnly = true)
    public NotificationTemplate findActive(String tenantId, String maisonId, String templateCode,
                                           String channel, String locale) {
        if (tenantId == null || templateCode == null || channel == null) return null;
        String effectiveMaison = maisonId == null || maisonId.isBlank() ? tenantId : maisonId;
        String effectiveLocale = locale == null || locale.isBlank() ? "zh-CN" : locale;
        NotificationTemplate found = repository.findFirstByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleAndStatus(
            tenantId, effectiveMaison, templateCode.toUpperCase(Locale.ROOT), channel.toUpperCase(Locale.ROOT),
            effectiveLocale, "ACTIVE").orElse(null);
        if (found != null) return found;
        // locale fallback: any active template for the same code/channel
        return repository.findByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleOrderByVersionNoDesc(
                tenantId, effectiveMaison, templateCode.toUpperCase(Locale.ROOT), channel.toUpperCase(Locale.ROOT),
                effectiveLocale).stream().filter(t -> "ACTIVE".equals(t.getStatus())).findFirst().orElse(null);
    }

    private NotificationTemplate require(Long id) {
        if (id == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "template id is required");
        NotificationTemplate template = repository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "template not found: " + id));
        TransactionScope scope = requireScope();
        if (!scope.getTenantId().equals(template.getTenantId())
            || !effectiveMaison(scope).equals(template.getMaisonId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "template not found: " + id);
        }
        return template;
    }

    private Map<String, Object> view(NotificationTemplate t) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", t.getId());
        v.put("tenantId", t.getTenantId());
        v.put("maisonId", t.getMaisonId());
        v.put("templateCode", t.getTemplateCode());
        v.put("channel", t.getChannel());
        v.put("locale", t.getLocale());
        v.put("versionNo", t.getVersionNo());
        v.put("subjectTemplate", t.getSubjectTemplate());
        v.put("contentTemplate", t.getContentTemplate());
        v.put("status", t.getStatus());
        v.put("createdBy", t.getCreatedBy());
        v.put("approvedBy", t.getApprovedBy());
        v.put("activatedBy", t.getActivatedBy());
        v.put("createdAt", t.getCreatedAt());
        v.put("approvedAt", t.getApprovedAt());
        v.put("activatedAt", t.getActivatedAt());
        v.put("retiredAt", t.getRetiredAt());
        return v;
    }

    private TransactionScope requireScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage notification templates");
        }
        return scope;
    }

    private TransactionScope scopeOf(NotificationTemplate t) {
        return TransactionScope.builder().tenantId(t.getTenantId()).maisonId(t.getMaisonId()).build();
    }

    private static String effectiveMaison(TransactionScope scope) {
        return scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
    }

    private static String actor() {
        return VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system");
    }

    private void audit(TransactionScope scope, String action, String objectId, String outcome, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(scope.getTenantId(), "management-runtime", action, "NOTIFICATION_TEMPLATE",
                objectId, outcome, detail, null);
        } catch (Exception ignored) {
            // audit failure must not hide template result
        }
    }

    private static String requireText(Object raw, String field) {
        String value = text(raw);
        if (value == null) throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        return value;
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimToNull(String value) { return text(value); }

    private static String trimUpper(String value) {
        String s = text(value);
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return null;
    }
}
