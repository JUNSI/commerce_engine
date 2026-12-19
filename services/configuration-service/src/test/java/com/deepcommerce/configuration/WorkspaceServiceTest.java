package com.deepcommerce.configuration;

import com.deepcommerce.configuration.adapter.web.WorkspaceController;
import com.deepcommerce.configuration.application.service.ConfigItemService;
import com.deepcommerce.configuration.application.service.PolicyReleaseService;
import com.deepcommerce.configuration.application.service.WorkspaceService;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.configuration.domain.entity.Workspace;
import com.deepcommerce.configuration.domain.entity.WorkspaceCapabilityGrant;
import com.deepcommerce.configuration.domain.repository.WorkspaceCapabilityGrantRepository;
import com.deepcommerce.configuration.domain.repository.WorkspaceMembershipRepository;
import com.deepcommerce.configuration.domain.repository.WorkspaceRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkspaceServiceTest {

    @Mock WorkspaceRepository workspaceRepository;
    @Mock WorkspaceMembershipRepository membershipRepository;
    @Mock WorkspaceCapabilityGrantRepository capabilityRepository;
    @Mock ConfigItemService configItemService;
    @Mock PolicyReleaseService policyReleaseService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private WorkspaceService service;

    private Workspace groupWorkspace;
    private Workspace maisonWorkspace;

    @BeforeEach
    void setUp() {
        service = new WorkspaceService(workspaceRepository, membershipRepository, capabilityRepository,
            configItemService, objectMapper, policyReleaseService);

        groupWorkspace = workspace("group-richemont", "Richemont Group", "group", "group", null,
            "[{\"id\":\"cartier\",\"name\":\"Cartier\"},{\"id\":\"van-cleef\",\"name\":\"Van Cleef & Arpels\"}]");
        maisonWorkspace = workspace("maison-cartier", "Cartier Maison", "maison", "maison-a", "maison-a",
            "[{\"id\":\"cartier\",\"name\":\"Cartier\"}]");

        lenient().when(workspaceRepository.findById("group-richemont")).thenReturn(Optional.of(groupWorkspace));
        lenient().when(workspaceRepository.findById("maison-cartier")).thenReturn(Optional.of(maisonWorkspace));
        lenient().when(workspaceRepository.findAllByOrderByTypeAscIdAsc())
            .thenReturn(List.of(groupWorkspace, maisonWorkspace));
        lenient().when(membershipRepository.existsByWorkspaceIdAndSubject(anyString(), anyString()))
            .thenReturn(false);

        List<WorkspaceCapabilityGrant> groupGrants = List.of(
            grant("group-richemont", null, "campaign", "Campaign Discount", "web", "enabled"),
            grant("group-richemont", null, "payment", "Payment Processing", "web", "enabled"),
            grant("group-richemont", null, "order-create", "Order Creation", "web", "enabled"),
            grant("group-richemont", null, "governance.workspace-boundary", "Workspace Boundary Governance", "group", "enabled")
        );
        lenient().when(capabilityRepository.findByWorkspaceIdOrderByFeatureKeyAscChannelTypeAsc("group-richemont"))
            .thenReturn(groupGrants);

        List<WorkspaceCapabilityGrant> maisonGrants = List.of(
            grant("maison-cartier", "cartier", "campaign", "Campaign Discount", "web", "enabled"),
            grant("maison-cartier", "cartier", "payment", "Payment Processing", "web", "enabled"),
            grant("maison-cartier", "cartier", "payment", "Payment Processing", "retail", "disabled")
        );
        lenient().when(capabilityRepository.findByWorkspaceIdOrderByFeatureKeyAscChannelTypeAsc("maison-cartier"))
            .thenReturn(maisonGrants);
        lenient().when(capabilityRepository.findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(
            "maison-cartier", "cartier")).thenReturn(maisonGrants);
        lenient().when(capabilityRepository.findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(
            "group-richemont", "cartier")).thenReturn(groupGrants);
    }

    @Test
    void groupViewAndSessionDoNotExposeMaisonBrandsCapabilitiesChannelsOrCommercialKeys() {
        Map<String, Object> groupView = service.toView(groupWorkspace);
        assertThat(groupView.get("governanceOnly")).isEqualTo(true);
        assertThat((List<?>) groupView.get("brands")).isEmpty();

        Map<String, Object> session = service.sessionView(groupWorkspace);
        @SuppressWarnings("unchecked")
        Map<String, Object> workspaceView = (Map<String, Object>) session.get("workspace");
        assertThat((List<?>) workspaceView.get("brands")).isEmpty();
        assertThat((List<?>) session.get("brands")).isEmpty();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> capabilities = (List<Map<String, Object>>) session.get("capabilities");
        assertThat(capabilities).extracting(row -> row.get("featureKey"))
            .containsExactly("governance.workspace-boundary");
        assertThat(capabilities).noneMatch(row -> {
            String key = String.valueOf(row.get("featureKey"));
            return key.equals("campaign") || key.equals("payment") || key.equals("order-create")
                || key.equals("return") || key.equals("inventory") || key.equals("customer");
        });

        String sessionJson = toJson(session);
        assertThat(sessionJson).doesNotContain("Campaign Discount", "Payment Processing", "Order Creation",
            "discount.gold", "payment.max_amount", "payment.enabled", "web", "crc", "retail");
    }

    @Test
    void maisonResponsesKeepCommercialBrandsChannelsAndCapabilities() {
        Map<String, Object> maisonView = service.toView(maisonWorkspace);
        assertThat(maisonView.get("governanceOnly")).isEqualTo(false);
        assertThat((List<?>) maisonView.get("brands")).hasSize(1);

        List<Map<String, Object>> brands = service.brandsFor("maison-cartier");
        assertThat(brands).hasSize(1);
        assertThat(brands.get(0).get("id")).isEqualTo("cartier");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> channels = (List<Map<String, Object>>) brands.get(0).get("channels");
        assertThat(channels).extracting(ch -> ch.get("channel")).containsExactly("web", "crc", "retail");

        List<Map<String, Object>> capabilities = service.capabilityMatrix("maison-cartier", "cartier");
        assertThat(capabilities).extracting(row -> row.get("featureKey"))
            .contains("campaign", "payment");
    }

    @Test
    void workspaceListRemainsAvailableForSwitchingAndFiltersGroupPayload() {
        JwtVerifier.VerifiedToken token = token("admin", "group", Set.of("sys_admin"), Map.of());
        List<Workspace> accessible = service.accessibleWorkspaces(token);
        assertThat(accessible).extracting(Workspace::getId)
            .containsExactly("group-richemont", "maison-cartier");
        assertThat(accessible).extracting(Workspace::getType).containsExactly("group", "maison");
        // Group workspace entry is sanitized; Maison directory can be built from type=maison entries.
        Map<String, Object> groupView = service.toView(accessible.get(0));
        assertThat((List<?>) groupView.get("brands")).isEmpty();
        Map<String, Object> maisonView = service.toView(accessible.get(1));
        assertThat(maisonView.get("type")).isEqualTo("maison");
        assertThat(maisonView.get("name")).isEqualTo("Cartier Maison");
    }

    @Test
    void workspaceScopedTokenCannotReadAnotherWorkspaceCapabilitiesDirectly() {
        WorkspaceTokenService tokenService = org.mockito.Mockito.mock(WorkspaceTokenService.class);
        WorkspaceService workspaceService = org.mockito.Mockito.mock(WorkspaceService.class);
        WorkspaceController controller = new WorkspaceController(workspaceService, tokenService);

        JwtVerifier.VerifiedToken groupToken = token("admin", "group", Set.of("sys_admin"),
            Map.of("workspaceId", "group-richemont", "workspaceType", "group", "maison", ""));
        when(tokenService.verify("Bearer token")).thenReturn(groupToken);
        when(workspaceService.requireAccessible(groupToken, "maison-cartier")).thenReturn(maisonWorkspace);

        assertThatThrownBy(() -> controller.capabilities("maison-cartier", null, "Bearer token"))
            .isInstanceOf(DcException.class)
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));

        // Even without a workspaceId claim, a Group-tenant token cannot read Maison capabilities/brands.
        JwtVerifier.VerifiedToken groupTenantOnly = token("admin", "group", Set.of("sys_admin"), Map.of());
        when(tokenService.verify("Bearer group-token")).thenReturn(groupTenantOnly);
        when(workspaceService.requireAccessible(groupTenantOnly, "maison-cartier")).thenReturn(maisonWorkspace);
        assertThatThrownBy(() -> controller.brands("maison-cartier", "Bearer group-token"))
            .isInstanceOf(DcException.class)
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    private Workspace workspace(String id, String name, String type, String tenant, String maisonId, String brands) {
        Workspace workspace = new Workspace();
        workspace.setId(id);
        workspace.setName(name);
        workspace.setType(type);
        workspace.setTenantId(tenant);
        workspace.setMaisonId(maisonId);
        workspace.setBrandsJson(brands);
        workspace.setDescription(name + " desc");
        workspace.setSynthetic(true);
        return workspace;
    }

    private WorkspaceCapabilityGrant grant(String workspaceId, String brandId, String featureKey,
                                           String featureName, String channel, String status) {
        WorkspaceCapabilityGrant grant = new WorkspaceCapabilityGrant();
        grant.setWorkspaceId(workspaceId);
        grant.setBrandId(brandId);
        grant.setFeatureKey(featureKey);
        grant.setFeatureName(featureName);
        grant.setChannelType(channel);
        grant.setStatus(status);
        grant.setReason("test");
        grant.setSource("TEST");
        grant.setVersion(1);
        return grant;
    }

    private JwtVerifier.VerifiedToken token(String subject, String tenant, Set<String> roles,
                                            Map<String, Object> extraClaims) {
        java.util.Map<String, Object> claims = new java.util.LinkedHashMap<>(extraClaims);
        claims.put("tenant", tenant);
        return new JwtVerifier.VerifiedToken(subject, subject, tenant, "SERVICE", "iss", "admin-bff",
            roles, Set.of("admin"), "jti", false, claims);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
