package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.pdp.AccessReviewCampaign;
import com.deepcommerce.adminbff.domain.pdp.AccessReviewCampaignRepository;
import com.deepcommerce.adminbff.domain.pdp.AccessReviewItem;
import com.deepcommerce.adminbff.domain.pdp.AccessReviewItemRepository;
import com.deepcommerce.adminbff.domain.pdp.PdpDelegation;
import com.deepcommerce.adminbff.domain.pdp.PdpDelegationRepository;
import com.deepcommerce.adminbff.domain.security.RevokedIdentity;
import com.deepcommerce.adminbff.domain.security.RevokedIdentityRepository;
import com.deepcommerce.adminbff.infrastructure.security.AdminSessionRegistry;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import com.deepcommerce.platform.security.role.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * C-02 unified PDP, delegated administration and periodic access review campaigns.
 * Evaluation is default-deny, combines RBAC permission keys with data scope and field
 * scope, and delegation ensures a delegated admin can only grant a sub-set of their own
 * effective permissions and scopes.
 */
@Service
@RequiredArgsConstructor
public class PdpService {

    private final DataPermissionService dataPermissionService;
    private final PdpDelegationRepository delegationRepository;
    private final AccessReviewCampaignRepository campaignRepository;
    private final AccessReviewItemRepository itemRepository;
    private final RevokedIdentityRepository revokedIdentityRepository;
    private final AdminSessionRegistry sessionRegistry;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> evaluate(Map<String, Object> body) {
        UserContext ctx = requireContext();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "PDP request body is required");
        String permission = text(body.get("permission"));
        if (permission == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "permission is required");
        List<String> reasons = new ArrayList<>();
        boolean permissionAllowed = ctx.hasPermission(permission);
        if (!permissionAllowed) reasons.add("ROLE_PERMISSION_MISSING");
        boolean scopeAllowed = true;
        String storeCode = text(body.get("storeCode"));
        if (storeCode != null && !dataPermissionService.canAccessStore(storeCode)) {
            scopeAllowed = false;
            reasons.add("STORE_SCOPE_DENIED");
        }
        String sellingEntityId = text(body.get("sellingEntityId"));
        if (sellingEntityId != null && !dataPermissionService.canAccessSellingEntity(sellingEntityId)) {
            scopeAllowed = false;
            reasons.add("SELLING_ENTITY_SCOPE_DENIED");
        }
        String region = text(body.get("region"));
        if (region != null && !dataPermissionService.canAccessRegion(region)) {
            scopeAllowed = false;
            reasons.add("REGION_SCOPE_DENIED");
        }
        String channel = text(body.get("channel"));
        if (channel != null && !dataPermissionService.canAccessChannel(channel)) {
            scopeAllowed = false;
            reasons.add("CHANNEL_SCOPE_DENIED");
        }
        boolean groupReadOnly = ctx.isGroupWorkspace() && isWritePermission(permission);
        if (groupReadOnly) {
            reasons.add("GROUP_WORKSPACE_READ_ONLY");
        }
        List<Map<String, Object>> fieldDecisions = new ArrayList<>();
        Object rawFields = body.get("fields");
        if (rawFields instanceof List<?> fields) {
            for (Object raw : fields) {
                if (raw == null) continue;
                String field = String.valueOf(raw).trim();
                boolean allowedField = dataPermissionService.canViewField(field);
                Map<String, Object> decision = new LinkedHashMap<>();
                decision.put("field", field);
                decision.put("allowed", allowedField);
                decision.put("display", allowedField ? "CLEAR" : "MASKED");
                fieldDecisions.add(decision);
            }
        }
        boolean allowed = permissionAllowed && scopeAllowed && !groupReadOnly;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("allowed", allowed);
        out.put("permission", permission);
        out.put("risk", PermissionCatalog.riskOf(permission));
        out.put("stepUpRequired", PermissionCatalog.requiresStepUp(permission));
        out.put("subject", ctx.getUserId());
        out.put("roles", ctx.getRoles());
        out.put("tenantId", ctx.getTenantId());
        out.put("reasons", reasons);
        out.put("fieldDecisions", fieldDecisions);
        out.put("workspaceType", ctx.getWorkspaceType());
        out.put("groupReadOnly", ctx.isGroupWorkspace());
        out.put("evaluatedAt", LocalDateTime.now());
        return out;
    }

    @Transactional
    public Map<String, Object> createDelegation(Map<String, Object> body) {
        UserContext ctx = requireContext();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "delegation body is required");
        String delegatee = requireText(body.get("delegatee"), "delegatee");
        List<String> permissions = parsePermissions(body.get("permissions"));
        if (permissions.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "permissions are required");
        }
        for (String permission : permissions) {
            if (!ctx.hasPermission(permission)) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Delegator cannot grant permission they do not hold: " + permission);
            }
        }
        Map<String, Object> scope = body.get("scope") instanceof Map<?, ?> m ? castMap(m) : Map.of();
        validateDelegatedScope(ctx, scope);
        PdpDelegation delegation = new PdpDelegation();
        delegation.setDelegationNo("DEL-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT));
        delegation.setTenantId(ctx.getTenantId() == null ? "default" : ctx.getTenantId());
        delegation.setDelegator(actor(ctx));
        delegation.setDelegatee(delegatee);
        delegation.setPermissions(String.join(",", permissions));
        delegation.setScopeJson(writeJson(scope));
        delegation.setStatus("ACTIVE");
        long hours = body.get("expiresInHours") instanceof Number n ? n.longValue() : 24L;
        delegation.setExpiresAt(LocalDateTime.now().plusHours(Math.max(hours, 1)));
        delegation = delegationRepository.save(delegation);
        audit("PDP_DELEGATION_CREATE", delegation.getDelegationNo(), "SUCCESS",
            "delegator=" + delegation.getDelegator() + ";delegatee=" + delegatee + ";permissions=" + delegation.getPermissions());
        return delegationView(delegation);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listDelegations() {
        UserContext ctx = requireContext();
        String tenant = ctx.getTenantId() == null ? "default" : ctx.getTenantId();
        return delegationRepository.findByTenantIdOrderByCreatedAtDesc(tenant).stream()
            .map(this::delegationView).toList();
    }

    @Transactional
    public Map<String, Object> revokeDelegation(String delegationNo) {
        UserContext ctx = requireContext();
        PdpDelegation delegation = delegationRepository.findByDelegationNo(delegationNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Delegation not found: " + delegationNo));
        delegation.setStatus("REVOKED");
        delegation.setRevokedAt(LocalDateTime.now());
        delegation.setRevokedBy(actor(ctx));
        delegation = delegationRepository.save(delegation);
        audit("PDP_DELEGATION_REVOKE", delegationNo, "SUCCESS", "revokedBy=" + actor(ctx));
        return delegationView(delegation);
    }

    @Transactional
    public Map<String, Object> createCampaign(Map<String, Object> body) {
        UserContext ctx = requireContext();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "campaign body is required");
        String name = firstNonBlank(text(body.get("name")), "Access Review " + LocalDateTime.now());
        AccessReviewCampaign campaign = new AccessReviewCampaign();
        campaign.setCampaignNo("ARC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT));
        campaign.setTenantId(ctx.getTenantId() == null ? "default" : ctx.getTenantId());
        campaign.setName(name);
        campaign.setStatus("OPEN");
        long days = body.get("dueInDays") instanceof Number n ? n.longValue() : 7L;
        campaign.setDueAt(LocalDateTime.now().plusDays(Math.max(days, 1)));
        campaign.setCreatedBy(actor(ctx));
        campaign = campaignRepository.save(campaign);
        List<Map<String, Object>> itemSpecs = new ArrayList<>();
        if (body.get("items") instanceof List<?> list && !list.isEmpty()) {
            for (Object raw : list) {
                if (raw instanceof Map<?, ?> map) itemSpecs.add(castMap(map));
            }
        }
        if (itemSpecs.isEmpty()) {
            Map<String, Object> self = new LinkedHashMap<>();
            self.put("subject", ctx.getUserId());
            self.put("username", ctx.getUsername());
            self.put("roles", ctx.getRoles() == null ? List.of() : ctx.getRoles());
            itemSpecs.add(self);
        }
        for (Map<String, Object> spec : itemSpecs) {
            AccessReviewItem item = new AccessReviewItem();
            item.setCampaignId(campaign.getId());
            item.setSubject(firstNonBlank(text(spec.get("subject")), text(spec.get("userId"))));
            item.setUsername(firstNonBlank(text(spec.get("username")), item.getSubject()));
            item.setRoles(joinList(spec.get("roles")));
            item.setPermissionScope(joinList(spec.get("permissionScope")));
            item.setStatus("PENDING");
            itemRepository.save(item);
        }
        audit("ACCESS_REVIEW_CREATE", campaign.getCampaignNo(), "SUCCESS", "name=" + name + ";items=" + itemSpecs.size());
        return campaignView(campaign);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listCampaigns() {
        UserContext ctx = requireContext();
        String tenant = ctx.getTenantId() == null ? "default" : ctx.getTenantId();
        return campaignRepository.findByTenantIdOrderByCreatedAtDesc(tenant).stream()
            .map(this::campaignView).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCampaign(String campaignNo) {
        AccessReviewCampaign campaign = requireCampaign(campaignNo);
        return campaignView(campaign);
    }

    @Transactional
    public Map<String, Object> certifyItem(Long itemId, String note) {
        UserContext ctx = requireContext();
        AccessReviewItem item = requireItem(itemId);
        if (!"PENDING".equals(item.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Access review item already decided: " + item.getStatus());
        }
        item.setStatus("CERTIFIED");
        item.setReviewer(actor(ctx));
        item.setDecidedAt(LocalDateTime.now());
        item.setNote(note);
        item = itemRepository.save(item);
        completeCampaignIfDone(item.getCampaignId());
        audit("ACCESS_REVIEW_CERTIFY", String.valueOf(itemId), "SUCCESS", "username=" + item.getUsername());
        return itemView(item);
    }

    @Transactional
    public Map<String, Object> revokeItem(Long itemId, String note) {
        UserContext ctx = requireContext();
        AccessReviewItem item = requireItem(itemId);
        if (!"PENDING".equals(item.getStatus()) && !"CERTIFIED".equals(item.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Access review item cannot be revoked from status " + item.getStatus());
        }
        item.setStatus("REVOKED");
        item.setReviewer(actor(ctx));
        item.setDecidedAt(LocalDateTime.now());
        item.setNote(note);
        item = itemRepository.save(item);
        String target = firstNonBlank(item.getUsername(), item.getSubject());
        int sessionsRevoked = target == null ? 0
            : sessionRegistry.revokeByUsername(target, "access review revoke: " + (note == null ? "" : note));
        if (target != null && !revokedIdentityRepository.existsByUsername(target)) {
            RevokedIdentity revoked = new RevokedIdentity();
            revoked.setUsername(item.getUsername());
            revoked.setSubject(item.getSubject());
            revoked.setTenantId(ctx.getTenantId());
            revoked.setReason("Access review " + note);
            revoked.setRevokedBy(actor(ctx));
            revoked.setRevokedAt(LocalDateTime.now());
            revokedIdentityRepository.save(revoked);
        }
        completeCampaignIfDone(item.getCampaignId());
        audit("ACCESS_REVIEW_REVOKE", String.valueOf(itemId), "SUCCESS",
            "username=" + item.getUsername() + ";sessionsRevoked=" + sessionsRevoked);
        Map<String, Object> out = itemView(item);
        out.put("sessionsRevoked", sessionsRevoked);
        out.put("identityRevoked", true);
        return out;
    }

    private void validateDelegatedScope(UserContext ctx, Map<String, Object> scope) {
        if (ctx.hasRole("sys_admin")) return;
        if (scope == null || scope.isEmpty()) return;
        checkSubset(ctx.getStoreScope(), scope.get("stores"), "store");
        checkSubset(ctx.getChannelScope(), scope.get("channels"), "channel");
        checkSubset(ctx.getSellingEntityScope(), scope.get("sellingEntities"), "sellingEntity");
        checkSubset(ctx.getRegionScope(), scope.get("regions"), "region");
        checkSubset(ctx.getFieldScope(), scope.get("fields"), "field");
    }

    private void checkSubset(Set<String> owned, Object requested, String scopeName) {
        List<String> values = splitValues(requested);
        if (values.isEmpty()) return;
        if (owned == null || owned.isEmpty()) return;
        for (String value : values) {
            if (!owned.contains(value) && !owned.contains("*")) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Delegated " + scopeName + " scope exceeds delegator scope: " + value);
            }
        }
    }

    private Map<String, Object> campaignView(AccessReviewCampaign campaign) {
        List<AccessReviewItem> items = itemRepository.findByCampaignIdOrderByIdAsc(campaign.getId());
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", campaign.getId());
        v.put("campaignNo", campaign.getCampaignNo());
        v.put("tenantId", campaign.getTenantId());
        v.put("name", campaign.getName());
        v.put("status", campaign.getStatus());
        v.put("dueAt", campaign.getDueAt());
        v.put("createdBy", campaign.getCreatedBy());
        v.put("createdAt", campaign.getCreatedAt());
        v.put("completedAt", campaign.getCompletedAt());
        v.put("items", items.stream().map(this::itemView).toList());
        v.put("pendingCount", items.stream().filter(i -> "PENDING".equals(i.getStatus())).count());
        v.put("certifiedCount", items.stream().filter(i -> "CERTIFIED".equals(i.getStatus())).count());
        v.put("revokedCount", items.stream().filter(i -> "REVOKED".equals(i.getStatus())).count());
        return v;
    }

    private Map<String, Object> itemView(AccessReviewItem item) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", item.getId());
        v.put("campaignId", item.getCampaignId());
        v.put("subject", item.getSubject());
        v.put("username", item.getUsername());
        v.put("roles", item.getRoles());
        v.put("permissionScope", item.getPermissionScope());
        v.put("status", item.getStatus());
        v.put("reviewer", item.getReviewer());
        v.put("decidedAt", item.getDecidedAt());
        v.put("note", item.getNote());
        return v;
    }

    private Map<String, Object> delegationView(PdpDelegation d) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", d.getId());
        v.put("delegationNo", d.getDelegationNo());
        v.put("tenantId", d.getTenantId());
        v.put("delegator", d.getDelegator());
        v.put("delegatee", d.getDelegatee());
        v.put("permissions", d.getPermissions());
        v.put("scope", readJson(d.getScopeJson()));
        v.put("status", d.getStatus());
        v.put("expiresAt", d.getExpiresAt());
        v.put("createdAt", d.getCreatedAt());
        v.put("revokedAt", d.getRevokedAt());
        v.put("revokedBy", d.getRevokedBy());
        return v;
    }

    private void completeCampaignIfDone(Long campaignId) {
        AccessReviewCampaign campaign = campaignRepository.findById(campaignId).orElse(null);
        if (campaign == null || "COMPLETED".equals(campaign.getStatus())) return;
        long pending = itemRepository.countByCampaignIdAndStatus(campaignId, "PENDING");
        if (pending == 0) {
            campaign.setStatus("COMPLETED");
            campaign.setCompletedAt(LocalDateTime.now());
            Map<String, Object> summary = new LinkedHashMap<>();
            List<AccessReviewItem> items = itemRepository.findByCampaignIdOrderByIdAsc(campaignId);
            summary.put("total", items.size());
            summary.put("certified", items.stream().filter(i -> "CERTIFIED".equals(i.getStatus())).count());
            summary.put("revoked", items.stream().filter(i -> "REVOKED".equals(i.getStatus())).count());
            campaign.setSummaryJson(writeJson(summary));
            campaignRepository.save(campaign);
        }
    }

    private AccessReviewCampaign requireCampaign(String campaignNo) {
        UserContext ctx = requireContext();
        AccessReviewCampaign campaign = campaignRepository.findByCampaignNo(campaignNo == null ? "" : campaignNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Access review campaign not found: " + campaignNo));
        if (ctx.getTenantId() != null && !ctx.getTenantId().equals(campaign.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Access review campaign not found: " + campaignNo);
        }
        return campaign;
    }

    private AccessReviewItem requireItem(Long itemId) {
        AccessReviewItem item = itemRepository.findById(itemId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Access review item not found: " + itemId));
        requireCampaign(campaignRepository.findById(item.getCampaignId()).map(AccessReviewCampaign::getCampaignNo).orElse(""));
        return item;
    }

    private UserContext requireContext() {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return ctx;
    }

    private void audit(String action, String target, String result, String detail) {
        try {
            auditService.recordAction("PDP", target, action, UserContext.get() == null ? "system"
                : firstNonBlank(UserContext.get().getUsername(), UserContext.get().getUserId(), "system"),
                result, null, detail);
        } catch (Exception ignored) { /* PDP result remains authoritative */ }
    }

    private static boolean isWritePermission(String permission) {
        String lower = permission.toLowerCase(Locale.ROOT);
        return lower.contains(":edit") || lower.contains(":handle") || lower.contains(":create")
            || lower.contains(":delete") || lower.contains(":approve") || lower.contains(":adjust")
            || lower.contains(":export") || lower.contains(":switch") || lower.contains(":operate");
    }

    private static List<String> parsePermissions(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) out.add(String.valueOf(item).trim());
            }
        } else if (raw != null) {
            for (String part : String.valueOf(raw).split("[,\\s]+")) {
                if (!part.isBlank()) out.add(part.trim());
            }
        }
        return out.stream().distinct().toList();
    }

    private static List<String> splitValues(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof List<?> list) {
            return list.stream().filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(v -> String.valueOf(v).trim()).toList();
        }
        String value = String.valueOf(raw).trim();
        if (value.isEmpty()) return List.of();
        return List.of(value.split("\\s*,\\s*"));
    }

    private static String joinList(Object raw) {
        if (raw == null) return null;
        if (raw instanceof List<?> list) {
            String joined = list.stream().filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(v -> String.valueOf(v).trim()).distinct().reduce((a, b) -> a + "," + b).orElse(null);
            return joined;
        }
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value == null ? Map.of() : value); }
        catch (Exception e) { return "{}"; }
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return Map.of(); }
    }

    private static Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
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

    private static String actor(UserContext ctx) {
        return firstNonBlank(ctx.getUsername(), ctx.getUserId(), "system");
    }
}
