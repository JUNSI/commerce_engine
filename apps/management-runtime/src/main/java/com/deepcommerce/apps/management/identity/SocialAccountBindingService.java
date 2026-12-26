package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Social account binding registry with one-to-one customer/provider safety:
 * - same subject cannot be bound to two customers (anti account takeover)
 * - unbind is soft (UNBOUND) and audited
 * - profile sync respects customer profileConsent flag
 */
@Service
@RequiredArgsConstructor
public class SocialAccountBindingService {

    private final SocialAccountBindingRepository repository;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Value("${ce.identity.social-login.enabled:false}")
    private boolean enabled;

    @Transactional
    public Map<String, Object> bind(String customerId, String provider, String providerSubject,
                                    String openid, String unionid, String email, String displayName,
                                    Boolean profileConsent) {
        TransactionScope scope = requireScope();
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "social login module disabled");
        }
        String customer = requireText(customerId, "customerId");
        String prov = requireText(provider, "provider").toUpperCase(Locale.ROOT);
        String subject = requireText(providerSubject, "providerSubject");
        SocialAccountBinding existingSubject = repository
            .findByTenantIdAndProviderAndProviderSubject(scope.getTenantId(), prov, subject).orElse(null);
        if (existingSubject != null && "ACTIVE".equals(existingSubject.getStatus())
            && !customer.equals(existingSubject.getCustomerId())) {
            audit(scope, "SOCIAL_BIND_CONFLICT", subject, "FAILURE",
                "subject already bound to another customer");
            throw new DcException(DcErrorCode.CONFLICT,
                "Social identity is already bound to another customer");
        }
        SocialAccountBinding existingCustomer = repository
            .findFirstByTenantIdAndCustomerIdAndProviderAndStatus(scope.getTenantId(), customer, prov, "ACTIVE")
            .orElse(null);
        if (existingCustomer != null && !subject.equals(existingCustomer.getProviderSubject())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Customer already has an active binding for provider " + prov + "; unbind first");
        }
        SocialAccountBinding binding = existingSubject != null ? existingSubject : new SocialAccountBinding();
        if (binding.getId() == null) {
            binding.setTenantId(scope.getTenantId());
            binding.setProvider(prov);
            binding.setProviderSubject(subject);
        }
        binding.setMaisonId(scope.getMaisonId());
        binding.setCustomerId(customer);
        if (openid != null && !openid.isBlank()) binding.setOpenid(openid.trim());
        if (unionid != null && !unionid.isBlank()) binding.setUnionid(unionid.trim());
        if (email != null && !email.isBlank()) binding.setEmail(email.trim());
        if (displayName != null && !displayName.isBlank()) binding.setDisplayName(displayName.trim());
        if (profileConsent != null) binding.setProfileConsent(profileConsent);
        binding.setStatus("ACTIVE");
        binding.setLinkedAt(LocalDateTime.now());
        binding.setUnlinkedAt(null);
        binding.setUpdatedBy(actor());
        SocialAccountBinding saved = repository.save(binding);
        audit(scope, "SOCIAL_BIND", subject, "SUCCESS", "customer=" + customer + ";provider=" + prov);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> unbind(String customerId, String provider, String providerSubject) {
        TransactionScope scope = requireScope();
        if (!enabled) throw new DcException(DcErrorCode.FORBIDDEN, "social login module disabled");
        String customer = requireText(customerId, "customerId");
        String prov = requireText(provider, "provider").toUpperCase(Locale.ROOT);
        SocialAccountBinding binding = (providerSubject == null || providerSubject.isBlank()
            ? repository.findFirstByTenantIdAndCustomerIdAndProviderAndStatus(scope.getTenantId(), customer, prov, "ACTIVE")
            : repository.findByTenantIdAndProviderAndProviderSubject(scope.getTenantId(), prov, providerSubject.trim()))
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Social binding not found"));
        if (!customer.equals(binding.getCustomerId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Social binding not found for customer");
        }
        binding.setStatus("UNBOUND");
        binding.setUnlinkedAt(LocalDateTime.now());
        binding.setUpdatedBy(actor());
        SocialAccountBinding saved = repository.save(binding);
        audit(scope, "SOCIAL_UNBIND", binding.getProviderSubject(), "SUCCESS", "customer=" + customer);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> updateConsent(String customerId, String provider, boolean consent) {
        TransactionScope scope = requireScope();
        if (!enabled) throw new DcException(DcErrorCode.FORBIDDEN, "social login module disabled");
        String customer = requireText(customerId, "customerId");
        String prov = requireText(provider, "provider").toUpperCase(Locale.ROOT);
        SocialAccountBinding binding = repository
            .findFirstByTenantIdAndCustomerIdAndProviderAndStatus(scope.getTenantId(), customer, prov, "ACTIVE")
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Social binding not found"));
        binding.setProfileConsent(consent);
        binding.setUpdatedBy(actor());
        if (!consent) {
            binding.setEmail(null);
            binding.setDisplayName(null);
        }
        SocialAccountBinding saved = repository.save(binding);
        audit(scope, consent ? "SOCIAL_CONSENT_GRANTED" : "SOCIAL_CONSENT_WITHDRAWN",
            binding.getProviderSubject(), "SUCCESS", "customer=" + customer);
        return view(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String customerId) {
        TransactionScope scope = requireScope();
        String customer = requireText(customerId, "customerId");
        return repository.findByTenantIdAndCustomerIdOrderByUpdatedAtDesc(scope.getTenantId(), customer)
            .stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> profile(String customerId) {
        TransactionScope scope = requireScope();
        String customer = requireText(customerId, "customerId");
        List<SocialAccountBinding> bindings = repository
            .findByTenantIdAndCustomerIdOrderByUpdatedAtDesc(scope.getTenantId(), customer);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customerId", customer);
        out.put("bindings", bindings.stream().map(this::view).toList());
        bindings.stream().filter(b -> "ACTIVE".equals(b.getStatus()) && Boolean.TRUE.equals(b.getProfileConsent()))
            .findFirst().ifPresent(b -> {
                out.put("displayName", b.getDisplayName());
                out.put("email", b.getEmail());
            });
        out.put("profileSyncAllowed", bindings.stream()
            .anyMatch(b -> "ACTIVE".equals(b.getStatus()) && Boolean.TRUE.equals(b.getProfileConsent())));
        return out;
    }

    private Map<String, Object> view(SocialAccountBinding b) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", b.getId());
        v.put("tenantId", b.getTenantId());
        v.put("maisonId", b.getMaisonId());
        v.put("customerId", b.getCustomerId());
        v.put("provider", b.getProvider());
        v.put("providerSubject", b.getProviderSubject());
        v.put("openid", b.getOpenid());
        v.put("unionid", b.getUnionid());
        v.put("email", b.getEmail());
        v.put("displayName", b.getDisplayName());
        v.put("status", b.getStatus());
        v.put("profileConsent", b.getProfileConsent());
        v.put("linkedAt", b.getLinkedAt());
        v.put("unlinkedAt", b.getUnlinkedAt());
        v.put("updatedBy", b.getUpdatedBy());
        v.put("updatedAt", b.getUpdatedAt());
        return v;
    }

    private TransactionScope requireScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage customer social bindings");
        }
        return scope;
    }

    private static String actor() {
        return VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system");
    }

    private void audit(TransactionScope scope, String action, String subject, String outcome, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(scope.getTenantId(), "management-runtime", action, "SOCIAL_BINDING",
                subject, outcome, detail, null);
        } catch (Exception ignored) {
            // audit failure must not hide binding result
        }
    }

    private static String requireText(String raw, String field) {
        String value = raw == null ? null : raw.trim();
        if (value == null || value.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        }
        return value;
    }
}
