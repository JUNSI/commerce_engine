package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.Customer;
import com.deepcommerce.adminbff.domain.entity.CustomerRepository;
import com.deepcommerce.adminbff.domain.privacy.PrivacyErasureRecord;
import com.deepcommerce.adminbff.domain.privacy.PrivacyErasureRecordRepository;
import com.deepcommerce.adminbff.domain.privacy.PrivacyLegalHold;
import com.deepcommerce.adminbff.domain.privacy.PrivacyLegalHoldRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * C-06 privacy data lifecycle: local privacy-vault subject registry (encrypted phone/email),
 * legal hold (blocks erasure), PIPL erasure/anonymization with audit records.
 */
@Service
@RequiredArgsConstructor
public class PrivacyLifecycleService {

    private final CustomerRepository customerRepository;
    private final PrivacyLegalHoldRepository holdRepository;
    private final PrivacyErasureRecordRepository erasureRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> registerSubject(Map<String, Object> body) {
        String tenantId = requireTenant();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "subject body is required");
        String name = requireText(body.get("name"), "name");
        String phone = text(body.get("phone"));
        String email = text(body.get("email"));
        String customerNo = firstNonBlank(text(body.get("customerNo")),
            "PV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        if (customerRepository.findByCustomerNo(customerNo).isPresent()) {
            throw new DcException(DcErrorCode.CONFLICT, "Privacy subject already exists: " + customerNo);
        }
        Customer customer = new Customer();
        customer.setCustomerNo(customerNo);
        customer.setName(name);
        customer.setPhone(phone);
        customer.setEmail(email);
        customer.setTier("standard");
        customer.setStatus("ACTIVE");
        customer.setStoreCode(text(body.get("storeCode")));
        customer = customerRepository.save(customer);
        audit("PRIVACY_SUBJECT_REGISTER", customerNo, "SUCCESS",
            "phoneEncrypted=" + com.deepcommerce.platform.pii.PiiCrypto.isConfigured()
                + ";emailEncrypted=" + com.deepcommerce.platform.pii.PiiCrypto.isConfigured());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", customer.getId());
        out.put("customerNo", customer.getCustomerNo());
        out.put("tenantId", tenantId);
        out.put("name", customer.getName());
        out.put("phoneMasked", maskPhone(customer.getPhone()));
        out.put("emailMasked", maskEmail(customer.getEmail()));
        out.put("status", customer.getStatus());
        out.put("piiEncryptionActive", com.deepcommerce.platform.pii.PiiCrypto.isConfigured());
        return out;
    }

    @Transactional
    public Map<String, Object> setLegalHold(String customerId, String reason) {
        String tenantId = requireTenant();
        String customer = requireText(customerId, "customerId");
        String effectiveReason = requireText(reason, "reason");
        PrivacyLegalHold hold = new PrivacyLegalHold();
        hold.setTenantId(tenantId);
        hold.setCustomerId(customer);
        hold.setReason(effectiveReason);
        hold.setStatus("ACTIVE");
        hold.setCreatedBy(actor());
        hold = holdRepository.save(hold);
        audit("PRIVACY_LEGAL_HOLD_SET", customer, "SUCCESS", "holdId=" + hold.getId() + ";reason=" + effectiveReason);
        return holdView(hold);
    }

    @Transactional
    public Map<String, Object> releaseLegalHold(Long id, String note) {
        String tenantId = requireTenant();
        PrivacyLegalHold hold = holdRepository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Legal hold not found: " + id));
        if (!tenantId.equals(hold.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Legal hold not found: " + id);
        }
        hold.setStatus("RELEASED");
        hold.setReleasedAt(LocalDateTime.now());
        hold.setReleasedBy(actor());
        hold = holdRepository.save(hold);
        audit("PRIVACY_LEGAL_HOLD_RELEASE", hold.getCustomerId(), "SUCCESS",
            "holdId=" + id + ";note=" + (note == null ? "" : note));
        return holdView(hold);
    }

    @Transactional(noRollbackFor = DcException.class)
    public Map<String, Object> erase(String customerId, String reason) {
        String tenantId = requireTenant();
        String customerRef = requireText(customerId, "customerId");
        String effectiveReason = firstNonBlank(reason, "PIPL_ERASURE_REQUEST");
        PrivacyErasureRecord record = new PrivacyErasureRecord();
        record.setErasureNo("ERA-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT));
        record.setTenantId(tenantId);
        record.setCustomerId(customerRef);
        record.setReason(effectiveReason);
        record.setRequestedBy(actor());
        List<PrivacyLegalHold> holds = holdRepository.findByTenantIdAndCustomerIdAndStatus(tenantId, customerRef, "ACTIVE");
        if (!holds.isEmpty()) {
            record.setStatus("BLOCKED_LEGAL_HOLD");
            record.setDetailsJson(writeJson(Map.of(
                "legalHoldIds", holds.stream().map(PrivacyLegalHold::getId).toList(),
                "anonymized", false)));
            erasureRepository.save(record);
            audit("PRIVACY_ERASURE", customerRef, "BLOCKED", "active legal holds=" + holds.size());
            throw new DcException(DcErrorCode.CONFLICT,
                "Erasure blocked by active legal hold(s): " + holds.stream().map(PrivacyLegalHold::getId).toList());
        }
        Optional<Customer> existing = resolveCustomer(customerRef);
        if (existing.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Privacy subject not found: " + customerRef);
        }
        Customer customer = existing.get();
        String customerNo = customer.getCustomerNo();
        customer.setName("ANONYMIZED");
        customer.setPhone(null);
        customer.setEmail(null);
        customer.setStoreCode(null);
        customer.setStatus("ERASED");
        customerRepository.save(customer);
        record.setStatus("EXECUTED");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("customerNo", customerNo);
        details.put("anonymizedFields", List.of("name", "phone", "email", "storeCode"));
        details.put("anonymized", true);
        record.setDetailsJson(writeJson(details));
        record = erasureRepository.save(record);
        audit("PRIVACY_ERASURE", customerRef, "SUCCESS",
            "erasureNo=" + record.getErasureNo() + ";customerNo=" + customerNo);
        Map<String, Object> out = erasureView(record);
        out.put("customerNo", customerNo);
        out.put("anonymized", true);
        out.put("verification", Map.of(
            "name", customer.getName(),
            "phonePresent", customer.getPhone() != null,
            "emailPresent", customer.getEmail() != null,
            "status", customer.getStatus()));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(String customerId) {
        String tenantId = requireTenant();
        List<Map<String, Object>> holds = customerId == null || customerId.isBlank() ? List.of()
            : holdRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId.trim())
                .stream().map(this::holdView).toList();
        List<Map<String, Object>> erasures = customerId == null || customerId.isBlank()
            ? erasureRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(this::erasureView).toList()
            : erasureRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId.trim())
                .stream().map(this::erasureView).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenantId);
        out.put("customerId", customerId);
        out.put("activeLegalHolds", holds.stream().filter(h -> "ACTIVE".equals(h.get("status"))).count());
        out.put("legalHolds", holds);
        out.put("erasures", erasures);
        return out;
    }

    private Optional<Customer> resolveCustomer(String ref) {
        if (ref.matches("^\\d+$")) {
            try {
                Optional<Customer> byId = customerRepository.findById(Long.parseLong(ref));
                if (byId.isPresent()) return byId;
            } catch (NumberFormatException ignored) { /* fall through */ }
        }
        return customerRepository.findByCustomerNo(ref);
    }

    private Map<String, Object> holdView(PrivacyLegalHold h) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", h.getId());
        v.put("tenantId", h.getTenantId());
        v.put("customerId", h.getCustomerId());
        v.put("reason", h.getReason());
        v.put("status", h.getStatus());
        v.put("createdBy", h.getCreatedBy());
        v.put("createdAt", h.getCreatedAt());
        v.put("releasedAt", h.getReleasedAt());
        v.put("releasedBy", h.getReleasedBy());
        return v;
    }

    private Map<String, Object> erasureView(PrivacyErasureRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("erasureNo", r.getErasureNo());
        v.put("tenantId", r.getTenantId());
        v.put("customerId", r.getCustomerId());
        v.put("status", r.getStatus());
        v.put("reason", r.getReason());
        v.put("requestedBy", r.getRequestedBy());
        v.put("details", readJson(r.getDetailsJson()));
        v.put("createdAt", r.getCreatedAt());
        return v;
    }

    private String requireTenant() {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getTenantId() == null || ctx.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if (ctx.isGroupWorkspace()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage customer privacy lifecycle");
        }
        return ctx.getTenantId();
    }

    private void audit(String action, String target, String result, String detail) {
        try {
            auditService.recordAction("PRIVACY", target, action, actor(), result, null, detail);
        } catch (Exception ignored) { /* privacy operation remains authoritative */ }
    }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception e) { return null; }
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return null; }
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        return phone.length() <= 4 ? "****" : phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private static String maskEmail(String email) {
        if (email == null || email.isBlank()) return null;
        int at = email.indexOf('@');
        if (at <= 1) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String requireText(Object raw, String field) {
        String value = raw == null ? null : String.valueOf(raw).trim();
        if (value == null || value.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        }
        return value;
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return "system";
        return firstNonBlank(ctx.getUsername(), ctx.getUserId(), "system");
    }
}
