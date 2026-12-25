package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * C-08 channel/partner/device identity registry: client credentials with scope/quota,
 * POS/CRC/Retail device binding + store scope + certificate fingerprint, partner
 * onboarding/approval/offboarding (revokes its clients) and marketplace read-only guard.
 */
@Service
@RequiredArgsConstructor
public class ChannelIdentityService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final List<String> ALLOWED_CHANNELS = List.of(
        "WEB", "MINI_PROGRAM", "POS", "CRC", "RETAIL", "PARTNER", "MARKETPLACE", "TMALL");
    private static final List<String> READ_ONLY_CHANNELS = List.of("MARKETPLACE", "TMALL");

    private final ChannelClientRepository clientRepository;
    private final DeviceBindingRepository deviceRepository;
    private final PartnerRegistrationRepository partnerRepository;

    private final Map<String, RateWindow> rateWindows = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Transactional
    public Map<String, Object> createClient(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "client body is required");
        String channel = requireChannel(body.get("channel"));
        String clientId = firstNonBlank(text(body.get("clientId")), "CHC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT));
        String secret = "ccs_" + randomToken(24);
        ChannelClient client = new ChannelClient();
        client.setClientId(clientId);
        client.setTenantId(scope.getTenantId());
        client.setMaisonId(firstNonBlank(text(body.get("maisonId")), effectiveMaison(scope)));
        client.setChannel(channel);
        client.setPartnerId(text(body.get("partnerId")));
        client.setStoreScope(normalizeList(body.get("storeScope")));
        client.setScopes(firstNonBlank(text(body.get("scopes")),
            READ_ONLY_CHANNELS.contains(channel) ? "marketplace:read" : "order:read,order:write"));
        client.setStatus("ACTIVE");
        client.setSecretHash(hash(secret));
        client.setQuotaPerMinute(intValue(body.get("quotaPerMinute"), 600));
        client = clientRepository.save(client);
        audit(scope, "CHANNEL_CLIENT_CREATE", clientId, "channel=" + channel + ";scopes=" + client.getScopes());
        Map<String, Object> out = clientView(client);
        out.put("clientSecret", secret);
        out.put("secretShownOnce", true);
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listClients() {
        TransactionScope scope = requireCommercialScope();
        return clientRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId())
            .stream().map(this::clientView).toList();
    }

    @Transactional
    public Map<String, Object> revokeClient(String clientId) {
        TransactionScope scope = requireCommercialScope();
        ChannelClient client = requireClient(scope, clientId);
        client.setStatus("REVOKED");
        client.setRevokedAt(LocalDateTime.now());
        client = clientRepository.save(client);
        audit(scope, "CHANNEL_CLIENT_REVOKE", clientId, "client revoked");
        return clientView(client);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> validateClient(Map<String, Object> body) {
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "validation body is required");
        String clientId = requireText(body.get("clientId"), "clientId");
        String secret = requireText(body.get("clientSecret"), "clientSecret");
        String tenantId = text(body.get("tenantId"));
        ChannelClient client = clientRepository.findByClientId(clientId)
            .orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN, "Invalid channel client credentials"));
        if (!MessageDigest.isEqual(hash(secret).getBytes(StandardCharsets.UTF_8),
            client.getSecretHash().getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Invalid channel client credentials");
        }
        if (!"ACTIVE".equals(client.getStatus())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Channel client is not active: " + client.getStatus());
        }
        if (tenantId != null && !tenantId.equals(client.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Channel client tenant mismatch");
        }
        if (client.getPartnerId() != null) {
            PartnerRegistration partner = partnerRepository.findByPartnerId(client.getPartnerId()).orElse(null);
            if (partner == null || !"ACTIVE".equals(partner.getStatus())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Partner is not active for client " + clientId);
            }
        }
        String requestedChannel = upper(text(body.get("channel")));
        if (requestedChannel != null && !requestedChannel.equals(client.getChannel())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Client is bound to channel " + client.getChannel() + " and cannot access " + requestedChannel);
        }
        String storeCode = text(body.get("storeCode"));
        if (storeCode != null && client.getStoreScope() != null && !client.getStoreScope().isBlank()) {
            List<String> allowed = List.of(client.getStoreScope().split(","));
            if (!allowed.contains(storeCode)) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Store " + storeCode + " is outside channel client store scope");
            }
        }
        String requiredScope = firstNonBlank(text(body.get("requiredScope")), text(body.get("action")), "order:read");
        boolean writeAction = requiredScope.toLowerCase(Locale.ROOT).contains("write")
            || requiredScope.toLowerCase(Locale.ROOT).contains("confirm")
            || requiredScope.toLowerCase(Locale.ROOT).contains("cancel");
        if (READ_ONLY_CHANNELS.contains(client.getChannel()) && writeAction) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Read-only channel client cannot perform write action: " + requiredScope);
        }
        if (!scopeAllowed(client.getScopes(), requiredScope)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Channel client lacks scope: " + requiredScope);
        }
        int quota = client.getQuotaPerMinute() == null ? 600 : client.getQuotaPerMinute();
        long remaining = consumeQuota(clientId, quota);
        audit(client, "CHANNEL_CLIENT_VALIDATE", clientId, "scope=" + requiredScope + ";remaining=" + remaining);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("allowed", true);
        out.put("clientId", clientId);
        out.put("channel", client.getChannel());
        out.put("tenantId", client.getTenantId());
        out.put("scopes", client.getScopes());
        out.put("storeScope", client.getStoreScope());
        out.put("readOnly", READ_ONLY_CHANNELS.contains(client.getChannel()));
        out.put("quotaPerMinute", quota);
        out.put("remainingQuota", remaining);
        return out;
    }

    @Transactional
    public Map<String, Object> bindDevice(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "device body is required");
        String deviceId = requireText(body.get("deviceId"), "deviceId");
        String storeCode = requireText(body.get("storeCode"), "storeCode");
        String channel = upper(requireText(body.get("channel"), "channel"));
        if (!List.of("POS", "CRC", "RETAIL").contains(channel)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Device channel must be POS, CRC or RETAIL");
        }
        String fingerprint = requireText(body.get("certificateFingerprint"), "certificateFingerprint");
        DeviceBinding device = deviceRepository.findByDeviceId(deviceId).orElseGet(DeviceBinding::new);
        if (device.getId() != null && !scope.getTenantId().equals(device.getTenantId())) {
            throw new DcException(DcErrorCode.CONFLICT, "Device is bound to another tenant");
        }
        if (device.getId() != null && "ACTIVE".equals(device.getStatus())
            && !fingerprint.equals(device.getCertificateFingerprint())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Device already active with a different certificate fingerprint; revoke before rebinding");
        }
        device.setDeviceId(deviceId);
        device.setTenantId(scope.getTenantId());
        device.setMaisonId(effectiveMaison(scope));
        device.setStoreCode(storeCode);
        device.setChannel(channel);
        device.setCertificateFingerprint(fingerprint);
        device.setStatus("ACTIVE");
        device.setRevokedAt(null);
        device = deviceRepository.save(device);
        audit(scope, "DEVICE_BIND", deviceId, "store=" + storeCode + ";channel=" + channel);
        return deviceView(device);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listDevices() {
        TransactionScope scope = requireCommercialScope();
        return deviceRepository.findByTenantIdOrderByBoundAtDesc(scope.getTenantId())
            .stream().map(this::deviceView).toList();
    }

    @Transactional
    public Map<String, Object> revokeDevice(String deviceId) {
        TransactionScope scope = requireCommercialScope();
        DeviceBinding device = requireDevice(scope, deviceId);
        device.setStatus("REVOKED");
        device.setRevokedAt(LocalDateTime.now());
        device = deviceRepository.save(device);
        audit(scope, "DEVICE_REVOKE", deviceId, "device revoked");
        return deviceView(device);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> validateDevice(Map<String, Object> body) {
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "device validation body is required");
        String deviceId = requireText(body.get("deviceId"), "deviceId");
        String fingerprint = requireText(body.get("certificateFingerprint"), "certificateFingerprint");
        String storeCode = text(body.get("storeCode"));
        String channel = upper(text(body.get("channel")));
        DeviceBinding device = deviceRepository.findByDeviceId(deviceId)
            .orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN, "Device is not bound"));
        if (!"ACTIVE".equals(device.getStatus())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Device binding is not active");
        }
        if (!device.getCertificateFingerprint().equals(fingerprint)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Device certificate fingerprint mismatch (tampered/copied)");
        }
        if (storeCode != null && !storeCode.equals(device.getStoreCode())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Device is bound to store " + device.getStoreCode() + "; cross-store access denied");
        }
        if (channel != null && !channel.equals(device.getChannel())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Device channel mismatch");
        }
        Map<String, Object> out = deviceView(device);
        out.put("allowed", true);
        return out;
    }

    @Transactional
    public Map<String, Object> registerPartner(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "partner body is required");
        String name = requireText(body.get("name"), "name");
        String partnerId = firstNonBlank(text(body.get("partnerId")),
            "PTR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        if (partnerRepository.findByPartnerId(partnerId).isPresent()) {
            throw new DcException(DcErrorCode.CONFLICT, "Partner already exists: " + partnerId);
        }
        PartnerRegistration partner = new PartnerRegistration();
        partner.setPartnerId(partnerId);
        partner.setTenantId(scope.getTenantId());
        partner.setMaisonId(effectiveMaison(scope));
        partner.setName(name);
        partner.setScopes(firstNonBlank(text(body.get("scopes")), "order:read"));
        partner.setStatus("PENDING");
        partner = partnerRepository.save(partner);
        audit(scope, "PARTNER_REGISTER", partnerId, "name=" + name);
        return partnerView(partner);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listPartners() {
        TransactionScope scope = requireCommercialScope();
        return partnerRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId())
            .stream().map(this::partnerView).toList();
    }

    @Transactional
    public Map<String, Object> approvePartner(String partnerId) {
        TransactionScope scope = requireCommercialScope();
        PartnerRegistration partner = requirePartner(scope, partnerId);
        partner.setStatus("ACTIVE");
        partner.setApprovedBy(actor());
        partner = partnerRepository.save(partner);
        audit(scope, "PARTNER_APPROVE", partnerId, "approvedBy=" + actor());
        return partnerView(partner);
    }

    @Transactional
    public Map<String, Object> suspendPartner(String partnerId) {
        TransactionScope scope = requireCommercialScope();
        PartnerRegistration partner = requirePartner(scope, partnerId);
        partner.setStatus("SUSPENDED");
        partner = partnerRepository.save(partner);
        audit(scope, "PARTNER_SUSPEND", partnerId, "suspended");
        return partnerView(partner);
    }

    @Transactional
    public Map<String, Object> offboardPartner(String partnerId) {
        TransactionScope scope = requireCommercialScope();
        PartnerRegistration partner = requirePartner(scope, partnerId);
        partner.setStatus("OFFBOARDED");
        partner = partnerRepository.save(partner);
        int revoked = 0;
        for (ChannelClient client : clientRepository.findByTenantIdAndPartnerId(scope.getTenantId(), partnerId)) {
            if (!"REVOKED".equals(client.getStatus())) {
                client.setStatus("REVOKED");
                client.setRevokedAt(LocalDateTime.now());
                clientRepository.save(client);
                revoked++;
            }
        }
        audit(scope, "PARTNER_OFFBOARD", partnerId, "clientsRevoked=" + revoked);
        Map<String, Object> out = partnerView(partner);
        out.put("revokedClients", revoked);
        return out;
    }

    private long consumeQuota(String clientId, int quota) {
        long minute = Instant.now().getEpochSecond() / 60;
        RateWindow window = rateWindows.computeIfAbsent(clientId, k -> new RateWindow());
        synchronized (window) {
            if (window.minute != minute) {
                window.minute = minute;
                window.count = 0;
            }
            window.count++;
            if (window.count > Math.max(quota, 1)) {
                throw new DcException(DcErrorCode.CONFLICT, "Channel client rate limit exceeded");
            }
            return Math.max(quota - window.count, 0);
        }
    }

    private ChannelClient requireClient(TransactionScope scope, String clientId) {
        ChannelClient client = clientRepository.findByClientId(clientId == null ? "" : clientId.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Channel client not found: " + clientId));
        if (!scope.getTenantId().equals(client.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Channel client not found: " + clientId);
        }
        return client;
    }

    private DeviceBinding requireDevice(TransactionScope scope, String deviceId) {
        DeviceBinding device = deviceRepository.findByDeviceId(deviceId == null ? "" : deviceId.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Device not found: " + deviceId));
        if (!scope.getTenantId().equals(device.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Device not found: " + deviceId);
        }
        return device;
    }

    private PartnerRegistration requirePartner(TransactionScope scope, String partnerId) {
        PartnerRegistration partner = partnerRepository.findByPartnerId(partnerId == null ? "" : partnerId.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Partner not found: " + partnerId));
        if (!scope.getTenantId().equals(partner.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Partner not found: " + partnerId);
        }
        return partner;
    }

    private Map<String, Object> clientView(ChannelClient c) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", c.getId());
        v.put("clientId", c.getClientId());
        v.put("tenantId", c.getTenantId());
        v.put("maisonId", c.getMaisonId());
        v.put("channel", c.getChannel());
        v.put("partnerId", c.getPartnerId());
        v.put("storeScope", c.getStoreScope());
        v.put("scopes", c.getScopes());
        v.put("status", c.getStatus());
        v.put("quotaPerMinute", c.getQuotaPerMinute());
        v.put("readOnly", READ_ONLY_CHANNELS.contains(c.getChannel()));
        v.put("createdAt", c.getCreatedAt());
        v.put("revokedAt", c.getRevokedAt());
        return v;
    }

    private Map<String, Object> deviceView(DeviceBinding d) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", d.getId());
        v.put("deviceId", d.getDeviceId());
        v.put("tenantId", d.getTenantId());
        v.put("maisonId", d.getMaisonId());
        v.put("storeCode", d.getStoreCode());
        v.put("channel", d.getChannel());
        v.put("certificateFingerprint", d.getCertificateFingerprint());
        v.put("status", d.getStatus());
        v.put("boundAt", d.getBoundAt());
        v.put("revokedAt", d.getRevokedAt());
        return v;
    }

    private Map<String, Object> partnerView(PartnerRegistration p) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", p.getId());
        v.put("partnerId", p.getPartnerId());
        v.put("tenantId", p.getTenantId());
        v.put("maisonId", p.getMaisonId());
        v.put("name", p.getName());
        v.put("scopes", p.getScopes());
        v.put("status", p.getStatus());
        v.put("approvedBy", p.getApprovedBy());
        v.put("createdAt", p.getCreatedAt());
        v.put("updatedAt", p.getUpdatedAt());
        return v;
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage channel/partner/device identity");
        }
        return scope;
    }

    private void audit(TransactionScope scope, String action, String objectId, String detail) {
        audit(scope.getTenantId(), action, objectId, detail);
    }

    private void audit(ChannelClient client, String action, String objectId, String detail) {
        audit(client.getTenantId(), action, objectId, detail);
    }

    private void audit(String tenantId, String action, String objectId, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(tenantId, "management-runtime", action, "CHANNEL_IDENTITY",
                objectId, "SUCCESS", detail, TraceContext.getTraceId().orElse(null));
        } catch (Exception ignored) { /* registry operation remains authoritative */ }
    }

    private static String requireChannel(Object raw) {
        String channel = upper(requireText(raw, "channel"));
        if (!ALLOWED_CHANNELS.contains(channel)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported channel: " + channel);
        }
        return channel;
    }

    private static boolean scopeAllowed(String granted, String required) {
        if (granted == null || granted.isBlank()) return false;
        for (String scope : granted.split("[ ,]+")) {
            String s = scope.trim();
            if (s.equals(required) || s.equals("*") || s.equals(required + ":write")
                || (required.startsWith(s + ":")) || (s.startsWith(required + ":"))) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeList(Object raw) {
        if (raw == null) return null;
        if (raw instanceof List<?> list) {
            return list.stream().filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(v -> String.valueOf(v).trim()).distinct()
                .reduce((a, b) -> a + "," + b).orElse(null);
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private static String randomToken(int bytes) {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        return HexFormat.of().formatHex(buf);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String effectiveMaison(TransactionScope scope) {
        return scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
    }

    private static String actor() {
        return VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system");
    }

    private static int intValue(Object raw, int fallback) {
        return raw instanceof Number n ? n.intValue() : fallback;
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

    private static String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static class RateWindow {
        long minute = -1;
        long count = 0;
    }
}
