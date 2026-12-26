package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.entity.Workspace;
import com.deepcommerce.configuration.domain.entity.WorkspaceCapabilityGrant;
import com.deepcommerce.configuration.domain.entity.WorkspaceMembership;
import com.deepcommerce.configuration.domain.repository.WorkspaceCapabilityGrantRepository;
import com.deepcommerce.configuration.domain.repository.WorkspaceMembershipRepository;
import com.deepcommerce.configuration.domain.repository.WorkspaceRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkspaceService {

    private static final List<String> CHANNELS = List.of("web", "crc", "retail");

    /**
     * Group workspaces are governance/technical workspaces and must never display Maison
     * commercial capabilities or brand channel authorisation. Only explicitly governance/
     * technical feature keys may pass the Group boundary filter.
     */
    private static final List<String> GOVERNANCE_FEATURE_PREFIXES = List.of(
        "governance.", "governance-",
        "platform.", "platform-",
        "security.", "security-",
        "audit.", "audit-",
        "workspace.", "workspace-",
        "resource.", "resource-",
        "technical.", "technical-"
    );

    private static final List<String> COMMERCIAL_FEATURE_PREFIXES = List.of(
        "order", "payment", "inventory", "return", "customer", "campaign",
        "discount", "refund", "cart", "checkout", "product", "commerce", "maison", "channel"
    );

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceCapabilityGrantRepository capabilityRepository;
    private final ConfigItemService configItemService;
    private final ObjectMapper objectMapper;
    private final PolicyReleaseService policyReleaseService;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    public static final String DEFAULT_POLICY_JSON = """
        {
          "payment": {
            "allowedMethods": ["ALIPAY", "WECHAT_PAY", "UNIONPAY"],
            "maxAmount": 100000,
            "currency": "CNY",
            "channels": {"web": true, "crc": true, "retail": false}
          },
          "discount": {
            "tiers": {"gold": 0.10, "platinum": 0.15},
            "channels": ["web", "crc"],
            "maxRate": 0.20,
            "retailAllowed": false
          },
          "continuity": {
            "decisions": {
              "OUT_OF_STOCK": "EXPLICIT_REJECTION",
              "STOCKOUT": "EXPLICIT_REJECTION",
              "TIMEOUT": "TECHNICAL_TIMEOUT",
              "UNAVAILABLE": "DEPENDENCY_UNAVAILABLE",
              "UNKNOWN": "UNKNOWN_OUTCOME",
              "AUTH_ERROR": "AUTH_OR_CONFIG_ERROR",
              "AUTHENTICATION_ERROR": "AUTH_OR_CONFIG_ERROR",
              "CONFIG_ERROR": "AUTH_OR_CONFIG_ERROR",
              "CONFIGURATION_ERROR": "AUTH_OR_CONFIG_ERROR",
              "NORMAL": "ALLOW",
              "SUCCESS": "ALLOW",
              "OK": "ALLOW"
            },
            "allowedActions": {
              "OUT_OF_STOCK": ["SAVE_BASKET", "SELECT_ALTERNATIVE", "CONTACT_ASSOCIATE"],
              "STOCKOUT": ["SAVE_BASKET", "SELECT_ALTERNATIVE", "CONTACT_ASSOCIATE"],
              "TIMEOUT": ["SAVE_BASKET", "CREATE_PENDING_CONFIRMATION", "QUERY_ORIGINAL_REFERENCE"],
              "UNAVAILABLE": ["SAVE_BASKET", "CONTACT_ASSOCIATE", "RETRY_LATER"],
              "UNKNOWN": ["QUERY_ORIGINAL_REFERENCE", "SAVE_BASKET", "CREATE_PENDING_CONFIRMATION"],
              "AUTH_ERROR": ["RE_AUTHENTICATE", "CONTACT_SUPPORT"],
              "AUTHENTICATION_ERROR": ["RE_AUTHENTICATE", "CONTACT_SUPPORT"],
              "CONFIG_ERROR": ["RE_AUTHENTICATE", "CONTACT_SUPPORT"],
              "CONFIGURATION_ERROR": ["RE_AUTHENTICATE", "CONTACT_SUPPORT"],
              "NORMAL": ["CONTINUE_CHECKOUT"],
              "SUCCESS": ["CONTINUE_CHECKOUT"],
              "OK": ["CONTINUE_CHECKOUT"]
            },
            "pendingConfirmation": {
              "OUT_OF_STOCK": false,
              "TIMEOUT": true,
              "UNAVAILABLE": true,
              "UNKNOWN": true,
              "AUTH_ERROR": false,
              "CONFIG_ERROR": false,
              "NORMAL": false
            },
            "nextAction": {
              "OUT_OF_STOCK": "SELECT_ALTERNATIVE",
              "TIMEOUT": "CREATE_PENDING_CONFIRMATION",
              "UNAVAILABLE": "RETRY_LATER",
              "UNKNOWN": "QUERY_ORIGINAL_REFERENCE",
              "AUTH_ERROR": "RE_AUTHENTICATE",
              "CONFIG_ERROR": "CONTACT_SUPPORT",
              "NORMAL": "CONTINUE_CHECKOUT"
            },
            "auditedRejects": ["OUT_OF_STOCK", "STOCKOUT"],
            "policyHardDenies": ["AUTH_ERROR", "AUTHENTICATION_ERROR", "CONFIG_ERROR", "CONFIGURATION_ERROR"],
            "inventoryPromise": false,
            "maxPendingAgeMinutes": 120,
            "limits": {
              "maxPendingAmount": 100000,
              "allowedOperations": ["CREATE_ORDER", "QUOTE", "PAYMENT", "CONTINUITY"],
              "allowedChannels": ["web", "crc", "retail"]
            }
          }
        }
        """;

    public boolean isGroupWorkspace(Workspace workspace) {
        return workspace != null && "group".equalsIgnoreCase(workspace.getType());
    }

    public boolean isAccessible(JwtVerifier.VerifiedToken token, Workspace workspace) {
        if (token == null) return false;
        Set<String> roles = token.roles();
        if (roles != null && (roles.contains("sys_admin") || roles.contains("group_admin"))) {
            return true;
        }
        if (token.tenant() != null && token.tenant().equals(workspace.getTenantId())) {
            return true;
        }
        return membershipRepository.existsByWorkspaceIdAndSubject(workspace.getId(), token.subject());
    }

    @Transactional(readOnly = true)
    public List<Workspace> accessibleWorkspaces(JwtVerifier.VerifiedToken token) {
        List<Workspace> all = workspaceRepository.findAllByOrderByTypeAscIdAsc();
        List<Workspace> accessible = new ArrayList<>();
        for (Workspace workspace : all) {
            if (isAccessible(token, workspace)) {
                accessible.add(workspace);
            }
        }
        return accessible;
    }

    public Workspace requireAccessible(JwtVerifier.VerifiedToken token, String workspaceId) {
        Workspace workspace = workspaceRepository.findById(workspaceId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Workspace not found: " + workspaceId));
        if (!isAccessible(token, workspace)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Workspace access denied");
        }
        return workspace;
    }

    public Map<String, Object> toView(Workspace workspace) {
        Map<String, Object> view = new LinkedHashMap<>();
        boolean group = isGroupWorkspace(workspace);
        view.put("id", workspace.getId());
        view.put("name", workspace.getName());
        view.put("type", workspace.getType());
        view.put("tenantId", workspace.getTenantId());
        view.put("maisonId", workspace.getMaisonId());
        view.put("description", workspace.getDescription());
        view.put("synthetic", workspace.getSynthetic());
        view.put("governanceOnly", group);
        if (group) {
            // Group must not expose Maison brand portfolios/channel state.
            view.put("brands", List.of());
        } else {
            try {
                view.put("brands", workspace.getBrandsJson() == null ? List.of()
                    : objectMapper.readValue(workspace.getBrandsJson(), new TypeReference<List<Map<String, Object>>>() {}));
            } catch (Exception e) {
                view.put("brands", List.of());
            }
        }
        return view;
    }

    /**
     * Session payload assembled behind the workspace boundary. Group sessions only receive
     * governance/technical capabilities and never return Maison brands/channel status.
     */
    public Map<String, Object> sessionView(Workspace workspace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("workspace", toView(workspace));
        body.put("capabilities", capabilityMatrix(workspace.getId(), null));
        body.put("brands", brandsFor(workspace.getId()));
        return body;
    }

    public List<Map<String, Object>> capabilityMatrix(String workspaceId, String brandId) {
        Optional<Workspace> workspace = workspaceRepository.findById(workspaceId);
        boolean group = workspace.map(this::isGroupWorkspace).orElse(false);
        if (group && brandId != null && !brandId.isBlank()) {
            // Group has no commercial brand-scoped capability view.
            return List.of();
        }
        List<WorkspaceCapabilityGrant> grants = brandId == null || brandId.isBlank()
            ? capabilityRepository.findByWorkspaceIdOrderByFeatureKeyAscChannelTypeAsc(workspaceId)
            : capabilityRepository.findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(workspaceId, brandId);
        if (group) {
            grants = grants.stream()
                .filter(grant -> isGovernanceCapability(grant.getFeatureKey()))
                .toList();
        }
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        for (WorkspaceCapabilityGrant grant : grants) {
            Map<String, Object> row = rows.computeIfAbsent(grant.getFeatureKey(), k -> {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("featureKey", grant.getFeatureKey());
                r.put("feature", grant.getFeatureName());
                r.put("channels", new LinkedHashMap<String, String>());
                r.put("reasons", new LinkedHashMap<String, String>());
                r.put("sources", new LinkedHashMap<String, String>());
                return r;
            });
            @SuppressWarnings("unchecked")
            Map<String, String> channels = (Map<String, String>) row.get("channels");
            channels.put(grant.getChannelType(), grant.getStatus());
            if (grant.getReason() != null && !grant.getReason().isBlank()) {
                @SuppressWarnings("unchecked")
                Map<String, String> reasons = (Map<String, String>) row.get("reasons");
                reasons.put(grant.getChannelType(), grant.getReason());
            }
            if (grant.getSource() != null && !grant.getSource().isBlank()) {
                @SuppressWarnings("unchecked")
                Map<String, String> sources = (Map<String, String>) row.get("sources");
                sources.put(grant.getChannelType(), grant.getSource());
            }
        }
        return new ArrayList<>(rows.values());
    }

    private boolean isGovernanceCapability(String featureKey) {
        if (featureKey == null || featureKey.isBlank()) return false;
        String key = featureKey.trim().toLowerCase(Locale.ROOT);
        for (String commercial : COMMERCIAL_FEATURE_PREFIXES) {
            if (key.equals(commercial) || key.startsWith(commercial + ".") || key.startsWith(commercial + "-")
                || key.startsWith(commercial + "_")) {
                return false;
            }
        }
        for (String governance : GOVERNANCE_FEATURE_PREFIXES) {
            if (key.startsWith(governance)) return true;
        }
        return false;
    }

    public List<Map<String, Object>> brandsFor(String workspaceId) {
        Optional<Workspace> found = workspaceRepository.findById(workspaceId);
        if (found.isEmpty()) {
            return List.of();
        }
        Workspace workspace = found.get();
        if (isGroupWorkspace(workspace)) {
            // Group has no commercial brand/channel list.
            return List.of();
        }
        try {
            List<Map<String, Object>> brands = workspace.getBrandsJson() == null
                ? List.<Map<String, Object>>of()
                : objectMapper.readValue(workspace.getBrandsJson(), new TypeReference<List<Map<String, Object>>>() {});
            List<Map<String, Object>> result = new ArrayList<>();
            for (Map<String, Object> brand : brands) {
                Map<String, Object> item = new LinkedHashMap<>(brand);
                item.put("authorized", true);
                List<Map<String, Object>> channels = new ArrayList<>();
                for (String channel : CHANNELS) {
                    Map<String, Object> ch = new LinkedHashMap<>();
                    ch.put("channel", channel);
                    ch.put("status", capabilityStatus(workspaceId, String.valueOf(brand.get("id")), channel));
                    channels.add(ch);
                }
                item.put("channels", channels);
                result.add(item);
            }
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    private String capabilityStatus(String workspaceId, String brandId, String channel) {
        List<WorkspaceCapabilityGrant> grants =
            capabilityRepository.findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(workspaceId, brandId);
        if (grants.isEmpty()) return "active";
        boolean active = grants.stream().anyMatch(g -> channel.equals(g.getChannelType())
            && ("enabled".equals(g.getStatus()) || "inherited".equals(g.getStatus())));
        boolean restricted = grants.stream().anyMatch(g -> channel.equals(g.getChannelType()) && "restricted".equals(g.getStatus()));
        if (active) return "active";
        if (restricted) return "restricted";
        return "inactive";
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedWhenEnabled() {
        if (!syntheticEnabled) {
            return;
        }
        try {
            ensureWorkspace("group-richemont", "Richemont Group", "group", "group", null,
                "[{\"id\":\"cartier\",\"name\":\"Cartier\"},{\"id\":\"van-cleef\",\"name\":\"Van Cleef & Arpels\"},{\"id\":\"montblanc\",\"name\":\"Montblanc\"}]",
                "Group governance workspace — technical and resource boundaries only");
            ensureWorkspace("maison-cartier", "Cartier Maison", "maison", "maison-a", "maison-a",
                "[{\"id\":\"cartier\",\"name\":\"Cartier\"}]", "Cartier commercial workspace");
            ensureWorkspace("maison-vca", "Van Cleef & Arpels", "maison", "maison-b", "maison-b",
                "[{\"id\":\"van-cleef\",\"name\":\"Van Cleef & Arpels\"}]", "VCA commercial workspace");

            for (String workspace : List.of("group-richemont", "maison-cartier", "maison-vca")) {
                ensureMembership(workspace, "admin", "sys_admin");
                ensureMembership(workspace, "dev-admin", "sys_admin");
            }

            seedCapabilities("group-richemont", null, List.of(
                List.of("order-create", "enabled", "enabled", "restricted", "Technical capability; brand decides enablement"),
                List.of("payment", "enabled", "enabled", "disabled", "Group resource boundary"),
                List.of("inventory", "enabled", "inherited", "enabled", "Platform capability"),
                List.of("return", "enabled", "restricted", "unavailable", "Predefined return path"),
                List.of("customer", "enabled", "enabled", "inherited", "Shared identity capability"),
                List.of("campaign", "enabled", "disabled", "unavailable", "Commercial policy belongs to Maison")
            ));
            seedCapabilities("maison-cartier", "cartier", List.of(
                List.of("order-create", "enabled", "enabled", "restricted", "Retail assisted sale requires store scope"),
                List.of("payment", "enabled", "enabled", "disabled", "Retail payment uses in-store POS"),
                List.of("inventory", "enabled", "inherited", "enabled", "From bound OMS"),
                List.of("return", "enabled", "restricted", "unavailable", "Retail return not enabled"),
                List.of("customer", "enabled", "enabled", "inherited", "Client profile"),
                List.of("campaign", "enabled", "disabled", "unavailable", "Online discount only")
            ));
            seedCapabilities("maison-vca", "van-cleef", List.of(
                List.of("order-create", "enabled", "restricted", "enabled", "CRC restricted to authorized clients"),
                List.of("payment", "enabled", "disabled", "enabled", "Retail permitted"),
                List.of("inventory", "enabled", "enabled", "inherited", "From bound OMS"),
                List.of("return", "enabled", "restricted", "restricted", "Requires supervisor"),
                List.of("customer", "enabled", "inherited", "enabled", "Client profile"),
                List.of("campaign", "enabled", "disabled", "unavailable", "Online discount only")
            ));

            configItemService.seedDefaultConfig();
            seedPolicyRelease("maison-a", "maison-a");
            seedPolicyRelease("maison-b", "maison-b");
            log.info("[Synthetic] Workspace/capability/config/policy seed ready");
        } catch (Exception e) {
            log.warn("[Synthetic] Workspace seed failed: {}", e.getMessage());
        }
    }

    private void ensureWorkspace(String id, String name, String type, String tenantId, String maisonId,
                                 String brandsJson, String description) {
        if (workspaceRepository.existsById(id)) return;
        Workspace w = new Workspace();
        w.setId(id);
        w.setName(name);
        w.setType(type);
        w.setTenantId(tenantId);
        w.setMaisonId(maisonId);
        w.setBrandsJson(brandsJson);
        w.setDescription(description);
        w.setSynthetic(true);
        workspaceRepository.save(w);
    }

    private void ensureMembership(String workspaceId, String subject, String roles) {
        if (membershipRepository.existsByWorkspaceIdAndSubject(workspaceId, subject)) return;
        WorkspaceMembership m = new WorkspaceMembership();
        m.setWorkspaceId(workspaceId);
        m.setSubject(subject);
        m.setRoles(roles);
        membershipRepository.save(m);
    }

    private void seedCapabilities(String workspaceId, String brandId, List<List<String>> rows) {
        Map<String, String> names = Map.of(
            "order-create", "Order Creation",
            "payment", "Payment Processing",
            "inventory", "Inventory Query",
            "return", "Return & Refund",
            "customer", "Customer Profile",
            "campaign", "Campaign Discount"
        );
        for (List<String> row : rows) {
            String featureKey = row.get(0);
            String featureName = names.getOrDefault(featureKey, featureKey);
            String web = row.get(1);
            String crc = row.get(2);
            String retail = row.get(3);
            String reason = row.size() > 4 ? row.get(4) : "Synthetic seed";
            ensureCapability(workspaceId, brandId, featureKey, featureName, "web", web, reason);
            ensureCapability(workspaceId, brandId, featureKey, featureName, "crc", crc, reason);
            ensureCapability(workspaceId, brandId, featureKey, featureName, "retail", retail, reason);
        }
    }

    private void ensureCapability(String workspaceId, String brandId, String featureKey, String featureName,
                                  String channel, String status, String reason) {
        List<WorkspaceCapabilityGrant> existing = brandId == null
            ? capabilityRepository.findByWorkspaceIdOrderByFeatureKeyAscChannelTypeAsc(workspaceId)
            : capabilityRepository.findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(workspaceId, brandId);
        boolean present = existing.stream().anyMatch(g -> featureKey.equals(g.getFeatureKey())
            && channel.equals(g.getChannelType()));
        if (present) return;
        WorkspaceCapabilityGrant grant = new WorkspaceCapabilityGrant();
        grant.setWorkspaceId(workspaceId);
        grant.setBrandId(brandId);
        grant.setFeatureKey(featureKey);
        grant.setFeatureName(featureName);
        grant.setChannelType(channel);
        grant.setStatus(status);
        grant.setReason(reason);
        grant.setSource("SYNTHETIC_SEED");
        grant.setVersion(1);
        capabilityRepository.save(grant);
    }

    private void seedPolicyRelease(String tenantId, String maisonId) {
        try {
            if (policyReleaseService.findActive(tenantId, maisonId, null, null).isPresent()) {
                return;
            }
            PolicyRelease draft = policyReleaseService.createDraft(tenantId, maisonId, null, null,
                DEFAULT_POLICY_JSON, "seed-creator");
            policyReleaseService.validate(draft.getReleaseNo(), "seed-validator");
            policyReleaseService.approve(draft.getReleaseNo(), "seed-approver-1", "synthetic seed approval 1");
            policyReleaseService.approve(draft.getReleaseNo(), "seed-approver-2", "synthetic seed approval 2");
            policyReleaseService.prepare(draft.getReleaseNo(), "seed-approver");
            policyReleaseService.activate(draft.getReleaseNo(), "seed-approver");
        } catch (Exception e) {
            log.warn("[Synthetic] Policy seed skipped for {}/{}: {}", tenantId, maisonId, e.getMessage());
        }
    }
}
