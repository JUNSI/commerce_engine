package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pre-activation policy impact analysis. Computes the effective scope, active baseline,
 * structured diff and affected decision surfaces without mutating any release.
 */
@Service
@RequiredArgsConstructor
public class PolicyImpactService {

    private final PolicyReleaseRepository releaseRepository;
    private final PolicyReleaseService releaseService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> analyze(String releaseNo) {
        PolicyRelease target = releaseRepository.findByReleaseNo(releaseNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Policy release not found: " + releaseNo));
        Optional<PolicyRelease> active = releaseService.findActive(target.getTenantId(), target.getMaisonId(),
            target.getMarketId(), target.getSellingEntityId());
        JsonNode before = active.map(r -> parse(r.getContentJson())).orElse(null);
        JsonNode after = parse(target.getContentJson());

        List<Map<String, Object>> added = new ArrayList<>();
        List<Map<String, Object>> removed = new ArrayList<>();
        List<Map<String, Object>> changed = new ArrayList<>();
        diff("", before, after, added, removed, changed);

        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", target.getTenantId());
        scope.put("maisonId", target.getMaisonId());
        scope.put("marketId", target.getMarketId());
        scope.put("sellingEntityId", target.getSellingEntityId());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("releaseNo", target.getReleaseNo());
        out.put("status", target.getStatus());
        out.put("scope", scope);
        out.put("activeReleaseNo", active.map(PolicyRelease::getReleaseNo).orElse(null));
        out.put("hasActiveBaseline", active.isPresent());
        out.put("hasChanges", !(added.isEmpty() && removed.isEmpty() && changed.isEmpty()));
        out.put("added", added);
        out.put("removed", removed);
        out.put("changed", changed);
        long changeCount = (long) added.size() + removed.size() + changed.size();
        out.put("changeCount", changeCount);
        out.put("affectedSurfaces", affectedSurfaces(added, removed, changed));
        out.put("summary", active.isPresent()
            ? changeCount == 0 ? "No content differences from active release"
                : changeCount + " content difference(s) from active release"
            : "No active baseline in this scope; activation will publish a new policy snapshot");
        out.put("dryRun", true);
        return out;
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Policy content is not valid JSON");
        }
    }

    private void diff(String path, JsonNode before, JsonNode after,
                      List<Map<String, Object>> added, List<Map<String, Object>> removed,
                      List<Map<String, Object>> changed) {
        if (before == null || before.isMissingNode() || before.isNull()) {
            if (after != null && !after.isMissingNode() && !after.isNull()) {
                added.add(entry(path, after));
            }
            return;
        }
        if (after == null || after.isMissingNode() || after.isNull()) {
            removed.add(entry(path, before));
            return;
        }
        if (before.isObject() && after.isObject()) {
            java.util.Set<String> names = new java.util.LinkedHashSet<>();
            before.fieldNames().forEachRemaining(names::add);
            after.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                String child = path.isEmpty() ? name : path + "." + name;
                diff(child, before.get(name), after.get(name), added, removed, changed);
            }
            return;
        }
        if (before.isArray() && after.isArray() && before.size() == after.size()) {
            for (int i = 0; i < before.size(); i++) {
                diff(path + "[" + i + "]", before.get(i), after.get(i), added, removed, changed);
            }
            return;
        }
        if (!before.equals(after)) {
            changed.add(entry(path, before, after));
        }
    }

    private Map<String, Object> entry(String path, JsonNode value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", path);
        m.put("value", value);
        return m;
    }

    private Map<String, Object> entry(String path, JsonNode before, JsonNode after) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", path);
        m.put("before", before);
        m.put("after", after);
        return m;
    }

    private List<String> affectedSurfaces(List<Map<String, Object>> added,
                                          List<Map<String, Object>> removed,
                                          List<Map<String, Object>> changed) {
        java.util.LinkedHashSet<String> surfaces = new java.util.LinkedHashSet<>();
        List<Map<String, Object>> all = new ArrayList<>();
        all.addAll(added); all.addAll(removed); all.addAll(changed);
        for (Map<String, Object> change : all) {
            String p = String.valueOf(change.get("path")).toLowerCase(java.util.Locale.ROOT);
            if (p.contains("price") || p.contains("discount") || p.contains("pricing")) surfaces.add("PRICING");
            if (p.contains("return") || p.contains("rma") || p.contains("refund")) surfaces.add("RETURNS");
            if (p.contains("continu") || p.contains("pending") || p.contains("threshold")) surfaces.add("CONTINUITY");
            if (p.contains("payment") || p.contains("tax") || p.contains("currency")) surfaces.add("PAYMENT");
            if (p.contains("notify") || p.contains("notification") || p.contains("consent")) surfaces.add("NOTIFICATION");
        }
        if (surfaces.isEmpty() && !all.isEmpty()) surfaces.add("POLICY_DECISION");
        return List.copyOf(surfaces);
    }
}
