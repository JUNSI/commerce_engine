package com.deepcommerce.apps.management.flags;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D-04 dynamic feature flags: tenant/Maison/channel scoped overrides with whitelist,
 * percentage rollout, kill switch, versioned history/rollback, audit and config drift checks.
 * Default is always OFF; kill switch immediately forces safe OFF.
 */
@Service
@RequiredArgsConstructor
public class RuntimeFeatureFlagService {

    private static final Map<String, String> DEFAULT_OFF_FLAGS = new LinkedHashMap<>();
    static {
        DEFAULT_OFF_FLAGS.put("CE_ORDER_ORCHESTRATION_ENABLED", "apps/commerce-runtime/src/main/resources/commerce-runtime.yml");
        DEFAULT_OFF_FLAGS.put("CE_INVENTORY_RESERVATION_ENABLED", "apps/commerce-runtime/src/main/resources/commerce-runtime.yml");
        DEFAULT_OFF_FLAGS.put("CE_RMA_EXTERNAL_CLOSURE_ENABLED", "apps/commerce-runtime/src/main/resources/commerce-runtime.yml");
        DEFAULT_OFF_FLAGS.put("CE_NOTIFICATION_TRANSPORT_WIRED", "apps/management-runtime/src/main/resources/management-runtime.yml");
        DEFAULT_OFF_FLAGS.put("CE_INTEGRATIONS_SYNC_OCP_ENABLED", "apps/integration-runtime/src/main/resources/integration-runtime.yml");
        DEFAULT_OFF_FLAGS.put("CE_ADMIN_HIGH_RISK_BREAK_GLASS_ENABLED", "services/admin-bff-service/src/main/resources/application.yml");
    }

    private final FeatureFlagOverrideRepository overrideRepository;
    private final FeatureFlagHistoryRepository historyRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Transactional
    public Map<String, Object> upsert(Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "feature flag body is required");
        String flagKey = requireFlagKey(body.get("flagKey"));
        String maisonId = resolutionMaison(scope, body.get("maisonId"));
        String channel = resolutionChannel(body.get("channel"));
        boolean enabled = bool(body.get("enabled"), false);
        boolean killSwitch = bool(body.get("killSwitch"), false);
        int rollout = percentage(body.get("rolloutPercentage"));
        String whitelist = whitelist(body.get("whitelist"));
        FeatureFlagOverride entity = overrideRepository
            .findByTenantIdAndMaisonIdAndChannelAndFlagKey(scope.getTenantId(), maisonId, channel, flagKey)
            .orElseGet(FeatureFlagOverride::new);
        boolean created = entity.getId() == null;
        if (created) {
            entity.setTenantId(scope.getTenantId());
            entity.setMaisonId(maisonId);
            entity.setChannel(channel);
            entity.setFlagKey(flagKey);
            entity.setVersion(0);
        }
        entity.setEnabled(enabled);
        entity.setKillSwitch(killSwitch);
        entity.setRolloutPercentage(rollout);
        entity.setWhitelist(whitelist);
        entity.setVersion((entity.getVersion() == null ? 0 : entity.getVersion()) + 1);
        entity.setUpdatedBy(actor());
        FeatureFlagOverride saved = overrideRepository.save(entity);
        recordHistory(saved, "UPSERT");
        audit(scope, "FEATURE_FLAG_UPSERT", flagKey,
            "maison=" + maisonId + ";channel=" + channel + ";enabled=" + enabled + ";killSwitch=" + killSwitch
                + ";rollout=" + rollout + ";version=" + saved.getVersion());
        Map<String, Object> out = view(saved);
        out.put("outcome", created ? "CREATED" : "UPDATED");
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> evaluate(String flagKey, String channel, String userId) {
        TransactionScope scope = requireCommercialScope();
        String key = requireFlagKey(flagKey);
        String effectiveChannel = resolutionChannel(channel == null ? "web" : channel);
        String requestedMaison = scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
        List<FeatureFlagOverride> candidates = overrideRepository
            .findByTenantIdAndFlagKeyOrderByMaisonIdAscChannelAsc(scope.getTenantId(), key);
        FeatureFlagOverride best = null;
        int bestScore = -1;
        for (FeatureFlagOverride candidate : candidates) {
            boolean maisonMatch = candidate.getMaisonId().equals(requestedMaison)
                || "*".equals(candidate.getMaisonId());
            boolean channelMatch = candidate.getChannel().equalsIgnoreCase(effectiveChannel)
                || "*".equals(candidate.getChannel());
            if (!maisonMatch || !channelMatch) continue;
            int score = ("*".equals(candidate.getMaisonId()) ? 0 : 2)
                + ("*".equals(candidate.getChannel()) ? 0 : 1);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        boolean enabled = false;
        boolean killSwitch = false;
        String reason;
        String matched = "DEFAULT_OFF";
        Integer version = null;
        if (best == null) {
            reason = "No override for scope; default OFF";
        } else {
            killSwitch = Boolean.TRUE.equals(best.getKillSwitch());
            version = best.getVersion();
            matched = best.getMaisonId() + "/" + best.getChannel();
            if (killSwitch) {
                enabled = false;
                reason = "Kill switch active; forced OFF";
            } else if (!Boolean.TRUE.equals(best.getEnabled())) {
                enabled = false;
                reason = "Override enabled=false";
            } else {
                List<String> allow = whitelistList(best.getWhitelist());
                if (userId != null && !userId.isBlank() && allow.contains(userId.trim())) {
                    enabled = true;
                    reason = "User is in whitelist";
                } else if (userId == null || userId.isBlank()) {
                    enabled = best.getRolloutPercentage() != null && best.getRolloutPercentage() >= 100;
                    reason = enabled ? "Rollout 100% (no user id)" : "User id absent and rollout < 100";
                } else {
                    int pct = best.getRolloutPercentage() == null ? 0 : best.getRolloutPercentage();
                    int bucket = Math.floorMod((key + "|" + userId).hashCode(), 100);
                    enabled = bucket < pct;
                    reason = "Bucket " + bucket + " < rollout " + pct;
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("flagKey", key);
        out.put("tenantId", scope.getTenantId());
        out.put("maisonId", requestedMaison);
        out.put("channel", effectiveChannel);
        out.put("userId", userId);
        out.put("enabled", enabled);
        out.put("killSwitch", killSwitch);
        out.put("source", best == null ? "DEFAULT_OFF" : "SCOPED_OVERRIDE");
        out.put("matchedOverride", matched);
        out.put("version", version);
        out.put("reason", reason);
        out.put("evaluatedAt", java.time.LocalDateTime.now());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list() {
        TransactionScope scope = requireCommercialScope();
        List<Map<String, Object>> rows = overrideRepository
            .findByTenantIdOrderByFlagKeyAscMaisonIdAscChannelAsc(scope.getTenantId())
            .stream().map(this::view).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", rows);
        out.put("total", rows.size());
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(String flagKey) {
        TransactionScope scope = requireCommercialScope();
        List<FeatureFlagHistory> rows = flagKey == null || flagKey.isBlank()
            ? historyRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId())
            : historyRepository.findByTenantIdAndFlagKeyOrderByCreatedAtDescIdDesc(scope.getTenantId(), flagKey.trim());
        List<Map<String, Object>> out = new ArrayList<>();
        for (FeatureFlagHistory row : rows) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", row.getId());
            v.put("flagKey", row.getFlagKey());
            v.put("maisonId", row.getMaisonId());
            v.put("channel", row.getChannel());
            v.put("versionNo", row.getVersionNo());
            v.put("action", row.getAction());
            v.put("actor", row.getActor());
            v.put("createdAt", row.getCreatedAt());
            v.put("snapshot", readJson(row.getSnapshotJson()));
            out.add(v);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> rollback(String flagKey, String channel, Integer versionNo, String maisonId) {
        TransactionScope scope = requireCommercialScope();
        String key = requireFlagKey(flagKey);
        if (versionNo == null || versionNo < 1) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "versionNo is required");
        }
        FeatureFlagHistory target = historyRepository
            .findFirstByTenantIdAndFlagKeyAndVersionNoOrderByIdDesc(scope.getTenantId(), key, versionNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "No history version " + versionNo + " for flag " + key));
        Map<String, Object> snapshot = castMap(readJson(target.getSnapshotJson()));
        String effectiveMaison = maisonId == null || maisonId.isBlank()
            ? target.getMaisonId() : maisonId.trim();
        String effectiveChannel = channel == null || channel.isBlank()
            ? target.getChannel() : resolutionChannel(channel);
        FeatureFlagOverride entity = overrideRepository
            .findByTenantIdAndMaisonIdAndChannelAndFlagKey(scope.getTenantId(), effectiveMaison, effectiveChannel, key)
            .orElseGet(FeatureFlagOverride::new);
        if (entity.getId() == null) {
            entity.setTenantId(scope.getTenantId());
            entity.setMaisonId(effectiveMaison);
            entity.setChannel(effectiveChannel);
            entity.setFlagKey(key);
            entity.setVersion(0);
        }
        entity.setEnabled(bool(snapshot.get("enabled"), false));
        entity.setKillSwitch(bool(snapshot.get("killSwitch"), false));
        entity.setRolloutPercentage(percentage(snapshot.get("rolloutPercentage")));
        entity.setWhitelist(snapshot.get("whitelist") == null ? null : String.valueOf(snapshot.get("whitelist")));
        entity.setVersion((entity.getVersion() == null ? 0 : entity.getVersion()) + 1);
        entity.setUpdatedBy(actor());
        FeatureFlagOverride saved = overrideRepository.save(entity);
        recordHistory(saved, "ROLLBACK_TO_V" + versionNo);
        audit(scope, "FEATURE_FLAG_ROLLBACK", key,
            "maison=" + effectiveMaison + ";channel=" + effectiveChannel + ";toVersion=" + versionNo
                + ";newVersion=" + saved.getVersion());
        Map<String, Object> out = view(saved);
        out.put("rolledBackToVersion", versionNo);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> drift() {
        List<Map<String, Object>> checks = new ArrayList<>();
        boolean drifted = false;
        for (Map.Entry<String, String> entry : DEFAULT_OFF_FLAGS.entrySet()) {
            String env = entry.getKey();
            String file = entry.getValue();
            Map<String, Object> check = new LinkedHashMap<>();
            check.put("flag", env);
            check.put("configFile", file);
            Path path = Path.of(file);
            if (!Files.exists(path)) {
                check.put("status", "UNKNOWN");
                check.put("detail", "Config file not present in current working directory");
                checks.add(check);
                continue;
            }
            try {
                String text = Files.readString(path);
                String expectedToken = env.replace("CE_", "").replace('_', '-').toLowerCase(Locale.ROOT);
                boolean offDefault = text.contains("${" + env + ":false}")
                    || text.contains(env + ":false");
                check.put("expectedDefault", false);
                check.put("status", offDefault ? "OK" : "DRIFTED");
                if (!offDefault) drifted = true;
                check.put("detail", offDefault ? "Runtime config defaults false" : "Expected default false not found for " + env);
            } catch (Exception e) {
                check.put("status", "ERROR");
                check.put("detail", e.getClass().getSimpleName());
                drifted = true;
            }
            checks.add(check);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("drifted", drifted);
        out.put("checked", checks.size());
        out.put("checks", checks);
        out.put("checkedAt", java.time.LocalDateTime.now());
        return out;
    }

    private void recordHistory(FeatureFlagOverride saved, String action) {
        try {
            FeatureFlagHistory history = new FeatureFlagHistory();
            history.setTenantId(saved.getTenantId());
            history.setMaisonId(saved.getMaisonId());
            history.setChannel(saved.getChannel());
            history.setFlagKey(saved.getFlagKey());
            history.setVersionNo(saved.getVersion());
            history.setAction(action);
            history.setActor(actor());
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("enabled", saved.getEnabled());
            snapshot.put("killSwitch", saved.getKillSwitch());
            snapshot.put("rolloutPercentage", saved.getRolloutPercentage());
            snapshot.put("whitelist", saved.getWhitelist());
            history.setSnapshotJson(objectMapper.writeValueAsString(snapshot));
            historyRepository.save(history);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, "Failed to record feature flag history");
        }
    }

    private Map<String, Object> view(FeatureFlagOverride f) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", f.getId());
        v.put("tenantId", f.getTenantId());
        v.put("maisonId", f.getMaisonId());
        v.put("channel", f.getChannel());
        v.put("flagKey", f.getFlagKey());
        v.put("enabled", f.getEnabled());
        v.put("killSwitch", f.getKillSwitch());
        v.put("rolloutPercentage", f.getRolloutPercentage());
        v.put("whitelist", whitelistList(f.getWhitelist()));
        v.put("version", f.getVersion());
        v.put("updatedBy", f.getUpdatedBy());
        v.put("updatedAt", f.getUpdatedAt());
        return v;
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot modify or evaluate commercial feature flags");
        }
        return scope;
    }

    private static String resolutionMaison(TransactionScope scope, Object requested) {
        String value = requested == null ? null : String.valueOf(requested).trim();
        if (value == null || value.isEmpty()) {
            value = scope.getMaisonId() == null || scope.getMaisonId().isBlank()
                ? scope.getTenantId() : scope.getMaisonId();
        }
        if (!"*".equals(value)) {
            String scopeMaison = scope.getMaisonId() == null || scope.getMaisonId().isBlank()
                ? scope.getTenantId() : scope.getMaisonId();
            if (!scopeMaison.equals(value)) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Feature flag Maison does not match authenticated scope");
            }
        }
        return value;
    }

    private static String resolutionChannel(Object raw) {
        String value = raw == null ? null : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
        return value == null || value.isEmpty() ? "*" : value;
    }

    private static String requireFlagKey(Object raw) {
        String key = raw == null ? null : String.valueOf(raw).trim();
        if (key == null || key.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "flagKey is required");
        }
        if (key.length() > 128 || !key.matches("^[A-Za-z0-9._:-]+$")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "flagKey contains invalid characters");
        }
        return key;
    }

    private static int percentage(Object raw) {
        if (raw == null) return 0;
        int value;
        if (raw instanceof Number n) value = n.intValue();
        else {
            try { value = Integer.parseInt(String.valueOf(raw).trim()); }
            catch (NumberFormatException e) { throw new DcException(DcErrorCode.INVALID_REQUEST, "rolloutPercentage must be numeric"); }
        }
        if (value < 0 || value > 100) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "rolloutPercentage must be between 0 and 100");
        }
        return value;
    }

    private static String whitelist(Object raw) {
        if (raw == null) return null;
        if (raw instanceof List<?> list) {
            String joined = list.stream().filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(v -> String.valueOf(v).trim()).distinct()
                .reduce((a, b) -> a + "," + b).orElse(null);
            return joined;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private static List<String> whitelistList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static boolean bool(Object raw, boolean fallback) {
        if (raw == null) return fallback;
        if (raw instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(raw));
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return Map.of(); }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return Map.of();
    }

    private static String actor() {
        return VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system");
    }

    private void audit(TransactionScope scope, String action, String objectId, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit(scope.getTenantId(), "management-runtime", action, "FEATURE_FLAG",
                objectId, "SUCCESS", detail, TraceContext.getTraceId().orElse(null));
        } catch (Exception ignored) { /* flag mutation remains authoritative */ }
    }
}
