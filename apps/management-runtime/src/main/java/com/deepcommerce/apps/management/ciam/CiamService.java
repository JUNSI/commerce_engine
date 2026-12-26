package com.deepcommerce.apps.management.ciam;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * C-07 customer CIAM + B-11 OTP step-up: OTP request/verify (rate-limited, hashed code,
 * single-use, attempt-locked), customer sessions (issue/check/revoke/logout/delete) and
 * short-lived OTP step-up proof tokens. SMS provider is an external HTTP endpoint; when
 * not configured the request fails closed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CiamService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final CustomerOtpChallengeRepository otpRepository;
    private final CustomerSessionRepository sessionRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Value("${ce.identity.ciam.otp.sms-endpoint:${CE_IDENTITY_OTP_SMS_ENDPOINT:}}")
    private String smsEndpoint;

    @Value("${ce.identity.ciam.otp.ttl-seconds:300}")
    private long otpTtlSeconds;

    @Value("${ce.identity.ciam.otp.max-per-window:5}")
    private int maxPerWindow;

    @Value("${ce.identity.ciam.otp.window-seconds:300}")
    private long otpWindowSeconds;

    @Value("${ce.identity.ciam.otp.max-attempts:5}")
    private int maxAttempts;

    @Value("${ce.identity.ciam.step-up-ttl-seconds:300}")
    private long stepUpTtlSeconds;

    @Value("${ce.identity.ciam.session-ttl-seconds:3600}")
    private long sessionTtlSeconds;

    @Transactional
    public Map<String, Object> requestOtp(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        String phone = requireText(body == null ? null : body.get("phone"), "phone");
        if (!phone.matches("^\\+?[0-9]{6,20}$")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "phone must be a valid phone number");
        }
        if (smsEndpoint == null || smsEndpoint.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "SMS provider endpoint is not configured (ce.identity.ciam.otp.sms-endpoint); OTP fails closed");
        }
        String phoneHash = sha256(scope.getTenantId() + ":" + phone);
        LocalDateTime windowStart = LocalDateTime.now().minusSeconds(Math.max(otpWindowSeconds, 1));
        long recent = otpRepository
            .findByTenantIdAndPhoneHashAndCreatedAtAfter(scope.getTenantId(), phoneHash, windowStart).size();
        if (recent >= Math.max(maxPerWindow, 1)) {
            throw new DcException(DcErrorCode.CONFLICT,
                "OTP rate limit exceeded for phone; retry after window");
        }
        String purpose = firstNonBlank(text(body.get("purpose")), "LOGIN").toUpperCase(Locale.ROOT);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        CustomerOtpChallenge challenge = new CustomerOtpChallenge();
        challenge.setChallengeId("OTP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 18).toUpperCase(Locale.ROOT));
        challenge.setTenantId(scope.getTenantId());
        challenge.setMaisonId(scope.getMaisonId());
        challenge.setPhone(phone);
        challenge.setPhoneHash(phoneHash);
        challenge.setCustomerId(firstNonBlank(text(body.get("customerId")), null));
        challenge.setPurpose(purpose);
        challenge.setCodeHash(sha256(scope.getTenantId() + ":" + phone + ":" + code));
        challenge.setAttempts(0);
        challenge.setMaxAttempts(Math.max(maxAttempts, 1));
        challenge.setStatus("PENDING");
        challenge.setExpiresAt(LocalDateTime.now().plusSeconds(Math.max(otpTtlSeconds, 30)));
        challenge = otpRepository.save(challenge);

        Map<String, Object> smsPayload = new LinkedHashMap<>();
        smsPayload.put("phone", phone);
        smsPayload.put("code", code);
        smsPayload.put("purpose", purpose);
        smsPayload.put("challengeId", challenge.getChallengeId());
        smsPayload.put("tenantId", scope.getTenantId());
        InternalHttpClient.Response response;
        try {
            response = InternalHttpClient.postJson(smsEndpoint,
                objectMapper.writeValueAsString(smsPayload), Map.of("Accept", "application/json"),
                Duration.ofSeconds(3));
        } catch (Exception e) {
            challenge.setStatus("DELIVERY_FAILED");
            otpRepository.save(challenge);
            audit(scope, "OTP_REQUEST", challenge.getChallengeId(), "FAILURE", "sms provider call failed");
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OTP SMS delivery failed: " + e.getClass().getSimpleName());
        }
        if (response.status() < 200 || response.status() >= 300) {
            challenge.setStatus("DELIVERY_FAILED");
            otpRepository.save(challenge);
            audit(scope, "OTP_REQUEST", challenge.getChallengeId(), "FAILURE", "sms HTTP " + response.status());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OTP SMS provider returned HTTP " + response.status());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("challengeId", challenge.getChallengeId());
        out.put("purpose", purpose);
        out.put("phoneMasked", maskPhone(phone));
        out.put("expiresAt", challenge.getExpiresAt());
        out.put("providerStatus", "SENT");
        out.put("simulated", false);
        audit(scope, "OTP_REQUEST", challenge.getChallengeId(), "SUCCESS", "purpose=" + purpose);
        return out;
    }

    @Transactional
    public Map<String, Object> verifyOtp(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        String challengeId = requireText(body == null ? null : body.get("challengeId"), "challengeId");
        String code = requireText(body.get("code"), "code");
        CustomerOtpChallenge challenge = otpRepository.findByChallengeId(challengeId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "OTP challenge not found"));
        if (!scope.getTenantId().equals(challenge.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "OTP challenge not found");
        }
        if (!"PENDING".equals(challenge.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "OTP challenge is not PENDING: " + challenge.getStatus());
        }
        if (challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            challenge.setStatus("EXPIRED");
            otpRepository.save(challenge);
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "OTP challenge has expired");
        }
        String expected = sha256(scope.getTenantId() + ":" + challenge.getPhone() + ":" + code);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
            challenge.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
            challenge.setAttempts((challenge.getAttempts() == null ? 0 : challenge.getAttempts()) + 1);
            if (challenge.getAttempts() >= challenge.getMaxAttempts()) {
                challenge.setStatus("LOCKED");
            }
            otpRepository.save(challenge);
            audit(scope, "OTP_VERIFY", challengeId, "FAILURE", "invalid code; attempts=" + challenge.getAttempts());
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid OTP code");
        }
        challenge.setStatus("VERIFIED");
        challenge.setConsumedAt(LocalDateTime.now());
        String stepUpToken = "OTPSU-" + UUID.randomUUID().toString().replace("-", "");
        challenge.setStepUpToken(stepUpToken);
        challenge.setStepUpExpiresAt(LocalDateTime.now().plusSeconds(Math.max(stepUpTtlSeconds, 30)));
        if (body.get("customerId") != null && challenge.getCustomerId() == null) {
            challenge.setCustomerId(String.valueOf(body.get("customerId")).trim());
        }
        challenge = otpRepository.save(challenge);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("verified", true);
        out.put("challengeId", challengeId);
        out.put("purpose", challenge.getPurpose());
        out.put("customerId", challenge.getCustomerId());
        out.put("stepUpToken", stepUpToken);
        out.put("stepUpExpiresAt", challenge.getStepUpExpiresAt());
        out.put("phoneMasked", maskPhone(challenge.getPhone()));
        if (Boolean.TRUE.equals(body.get("createSession"))) {
            String customerId = challenge.getCustomerId();
            if (customerId == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customerId is required to create a session");
            }
            Map<String, Object> session = issueSession(Map.of(
                "customerId", customerId,
                "channel", body.get("channel") == null ? "WEB" : body.get("channel"),
                "deviceId", body.get("deviceId") == null ? "unknown" : body.get("deviceId")));
            out.put("sessionId", session.get("sessionId"));
            out.put("sessionExpiresAt", session.get("expiresAt"));
        }
        audit(scope, "OTP_VERIFY", challengeId, "SUCCESS", "purpose=" + challenge.getPurpose());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> requireStepUpToken(String stepUpToken) {
        TransactionScope scope = requireCommercialScope();
        if (stepUpToken == null || stepUpToken.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "OTP step-up token is required");
        }
        CustomerOtpChallenge challenge = otpRepository
            .findFirstByTenantIdAndStepUpTokenAndStatusOrderByCreatedAtDesc(
                scope.getTenantId(), stepUpToken.trim(), "VERIFIED")
            .orElseThrow(() -> new DcException(DcErrorCode.UNAUTHORIZED, "Invalid OTP step-up token"));
        if (challenge.getStepUpExpiresAt() == null || challenge.getStepUpExpiresAt().isBefore(LocalDateTime.now())) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "OTP step-up token has expired");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", true);
        out.put("customerId", challenge.getCustomerId());
        out.put("phoneMasked", maskPhone(challenge.getPhone()));
        out.put("purpose", challenge.getPurpose());
        out.put("expiresAt", challenge.getStepUpExpiresAt());
        return out;
    }

    @Transactional
    public Map<String, Object> issueSession(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        String customerId = requireText(body == null ? null : body.get("customerId"), "customerId");
        String channel = firstNonBlank(text(body.get("channel")), "WEB").toUpperCase(Locale.ROOT);
        String deviceId = firstNonBlank(text(body.get("deviceId")), "unknown");
        CustomerSession session = new CustomerSession();
        session.setSessionId("CSES-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        session.setTenantId(scope.getTenantId());
        session.setMaisonId(scope.getMaisonId());
        session.setCustomerId(customerId);
        session.setChannel(channel);
        session.setDeviceId(deviceId);
        session.setStatus("ACTIVE");
        session.setExpiresAt(LocalDateTime.now().plusSeconds(Math.max(sessionTtlSeconds, 60)));
        session = sessionRepository.save(session);
        audit(scope, "CUSTOMER_SESSION_ISSUE", session.getSessionId(), "SUCCESS", "customer=" + customerId);
        return sessionView(session);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> checkSession(String sessionId) {
        TransactionScope scope = requireCommercialScope();
        CustomerSession session = requireSession(scope, sessionId);
        boolean expired = session.getExpiresAt() != null && session.getExpiresAt().isBefore(LocalDateTime.now());
        boolean active = "ACTIVE".equals(session.getStatus()) && !expired;
        Map<String, Object> out = sessionView(session);
        out.put("active", active);
        out.put("expired", expired);
        return out;
    }

    @Transactional
    public Map<String, Object> revokeSession(String sessionId, String reason) {
        TransactionScope scope = requireCommercialScope();
        CustomerSession session = requireSession(scope, sessionId);
        session.setStatus("REVOKED");
        session.setRevokedAt(LocalDateTime.now());
        session.setRevokedReason(reason == null ? "LOGOUT" : reason);
        session = sessionRepository.save(session);
        audit(scope, "CUSTOMER_SESSION_REVOKE", sessionId, "SUCCESS", "reason=" + session.getRevokedReason());
        return sessionView(session);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listSessions(String customerId) {
        TransactionScope scope = requireCommercialScope();
        String customer = requireText(customerId, "customerId");
        return sessionRepository.findByTenantIdAndCustomerIdOrderByIssuedAtDesc(scope.getTenantId(), customer)
            .stream().map(this::sessionView).toList();
    }

    @Transactional
    public Map<String, Object> deleteCustomer(String customerId) {
        TransactionScope scope = requireCommercialScope();
        String customer = requireText(customerId, "customerId");
        List<CustomerSession> sessions = sessionRepository
            .findByTenantIdAndCustomerIdOrderByIssuedAtDesc(scope.getTenantId(), customer);
        int revoked = 0;
        for (CustomerSession session : sessions) {
            if (!"REVOKED".equals(session.getStatus())) {
                session.setStatus("REVOKED");
                session.setRevokedAt(LocalDateTime.now());
                session.setRevokedReason("CUSTOMER_DELETED");
                sessionRepository.save(session);
                revoked++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customerId", customer);
        out.put("deleted", true);
        out.put("sessionsRevoked", revoked);
        out.put("deletedAt", LocalDateTime.now());
        out.put("traceId", TraceContext.getTraceId().orElse(null));
        audit(scope, "CUSTOMER_DELETE", customer, "SUCCESS", "sessionsRevoked=" + revoked);
        return out;
    }

    private CustomerSession requireSession(TransactionScope scope, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sessionId is required");
        }
        CustomerSession session = sessionRepository.findBySessionId(sessionId.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Customer session not found"));
        if (!scope.getTenantId().equals(session.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Customer session not found");
        }
        return session;
    }

    private Map<String, Object> sessionView(CustomerSession s) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("sessionId", s.getSessionId());
        v.put("tenantId", s.getTenantId());
        v.put("maisonId", s.getMaisonId());
        v.put("customerId", s.getCustomerId());
        v.put("channel", s.getChannel());
        v.put("deviceId", s.getDeviceId());
        v.put("status", s.getStatus());
        v.put("issuedAt", s.getIssuedAt());
        v.put("expiresAt", s.getExpiresAt());
        v.put("revokedAt", s.getRevokedAt());
        v.put("revokedReason", s.getRevokedReason());
        return v;
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage customer CIAM");
        }
        return scope;
    }

    private void audit(TransactionScope scope, String action, String subject, String outcome, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(scope.getTenantId(), "management-runtime", action, "CIAM",
                subject, outcome, detail, TraceContext.getTraceId().orElse(null));
        } catch (Exception ignored) { /* identity operation result remains authoritative */ }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() <= 4) return "****";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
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
}
