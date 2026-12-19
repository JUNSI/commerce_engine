package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceBoundaryTest {

    private final WorkspaceBoundaryInterceptor interceptor = new WorkspaceBoundaryInterceptor();

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void asGroup(String method, String path) {
        UserContext.set(UserContext.builder()
                .userId("group-admin")
                .username("group-admin")
                .roles(Set.of("sys_admin", "ops_lead"))
                .tenantId("group")
                .workspaceId("group-richemont")
                .build());
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        DcException ex = assertThrows(DcException.class,
                () -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        assertEquals(DcErrorCode.FORBIDDEN, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN"), ex.getMessage());
        assertTrue(ex.getMessage().contains("Group workspace"), ex.getMessage());
    }

    private void asMaison(String method, String path) {
        UserContext.set(UserContext.builder()
                .userId("maison-op")
                .username("maison-op")
                .roles(Set.of("ops_lead"))
                .tenantId("maison-a")
                .maisonId("maison-a")
                .workspaceId("maison-cartier")
                .build());
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void groupCannotReadCommercialDataOrInvokeCommercialWrites() {
        asGroup("GET", "/admin/api/v1/payments");
        asGroup("GET", "/admin/api/v1/orders/risk-review");
        asGroup("POST", "/admin/api/v1/orders/1/cancel");
        asGroup("GET", "/admin/api/v1/av/traces");
        asGroup("GET", "/admin/api/v1/dashboard/kpi");
        asGroup("GET", "/admin/api/v1/search/global");
        asGroup("GET", "/admin/api/v1/after-sales");
        asGroup("GET", "/admin/api/v1/returns");
        asGroup("GET", "/admin/api/v1/care-tickets");
        asGroup("GET", "/admin/api/v1/customers");
        asGroup("GET", "/admin/api/v1/sagas");
        asGroup("POST", "/admin/api/v1/sagas/payment-callback/ORD-1");
        asGroup("GET", "/admin/api/v1/pending-events");
        asGroup("POST", "/admin/api/v1/adapters/oms-sap/handoff");
        asGroup("GET", "/admin/api/v1/crm/webpower/sync-records");
    }

    @Test
    void groupCanUseTechnicalGovernanceBoundaries() {
        UserContext.set(UserContext.builder()
                .userId("group-admin")
                .roles(Set.of("sys_admin"))
                .tenantId("group")
                .workspaceId("group-richemont")
                .build());
        for (String path : new String[]{
                "/admin/api/v1/services/dependencies",
                "/admin/api/v1/services/dependencies/list",
                "/admin/api/v1/health/infrastructure",
                "/admin/api/v1/audit-logs",
                "/admin/api/v1/roles",
                "/admin/api/v1/permissions",
                "/admin/api/v1/sagas/definitions",
                "/admin/api/v1/discovery/services",
                "/admin/api/v1/mq/queues",
                "/admin/api/v1/adapters"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()), path);
        }
    }

    @Test
    void maisonAndSalesAssociateAccessIsPreserved() {
        asMaison("GET", "/admin/api/v1/payments");
        asMaison("POST", "/admin/api/v1/orders/1/cancel");
        asMaison("GET", "/admin/api/v1/av/traces");
        asMaison("GET", "/admin/api/v1/sagas");
        asMaison("GET", "/admin/api/v1/dashboard/kpi");

        UserContext.set(UserContext.builder()
                .userId("sa-1")
                .roles(Set.of("sa"))
                .tenantId("maison-a")
                .maisonId("maison-a")
                .workspaceId("maison-cartier")
                .build());
        assertFalse(UserContext.get().isGroupWorkspace());
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/orders"),
                new MockHttpServletResponse(), new Object()));
    }

    @Test
    void groupDetectedFromWorkspaceIdEvenWithoutTenantClaim() {
        UserContext.set(UserContext.builder()
                .userId("group-user")
                .roles(Set.of("ops_lead"))
                .workspaceId("group-richemont")
                .build());
        assertTrue(UserContext.get().isGroupWorkspace());
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/api/v1/payments");
        assertThrows(DcException.class,
                () -> interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void pathClassificationBoundaryUsesSegmentSafePrefixMatching() {
        assertTrue(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/orders"));
        assertTrue(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/orders/1"));
        assertTrue(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/av/traces/"));
        assertFalse(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/avatar"));
        assertFalse(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/sagas/definitions"));
        assertTrue(WorkspaceBoundaryInterceptor.isCommercialPath("/admin/api/v1/sagas/definitions-x"));
    }
}
