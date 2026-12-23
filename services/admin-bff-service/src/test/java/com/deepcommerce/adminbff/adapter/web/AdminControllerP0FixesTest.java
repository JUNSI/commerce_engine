package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.entity.SagaInstanceRepository;
import com.deepcommerce.adminbff.infrastructure.client.*;
import com.deepcommerce.adminbff.infrastructure.client.ExternalDependencyUnavailableException;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.proto.care.ListCareTicketsResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class AdminControllerP0FixesTest {

    static {
        if (System.getProperty("ce.auth.config.key") == null) {
            System.setProperty("ce.auth.config.key", "admin-bff-test-config-key");
        }
    }

    @MockBean private OrderServiceClient orderServiceClient;
    @MockBean private OrderAdminClient orderAdminClient;
    @MockBean private PaymentServiceClient paymentServiceClient;
    @MockBean private CareTicketAdminClient careTicketAdminClient;
    @MockBean private ApprovalAdminClient approvalAdminClient;
    @MockBean private ReconciliationAdminClient reconciliationAdminClient;
    @MockBean private WorkItemAdminClient workItemAdminClient;
    @MockBean private InfrastructureHealthService infrastructureHealthService;
    @MockBean private FeatureFlagAdminClient featureFlagAdminClient;
    @MockBean private ConfigEntryAdminClient configEntryAdminClient;
    @MockBean private ReferentialAdminClient referentialAdminClient;
    @MockBean private ComplianceRuleAdminClient complianceRuleAdminClient;
    @MockBean private CatalogServiceClient catalogServiceClient;
    @MockBean private CustomerServiceClient customerServiceClient;
    @MockBean private CampaignServiceClient campaignServiceClient;
    @MockBean private StoreAdminClient storeAdminClient;
    @MockBean private MasterDataProjectionClient masterDataProjectionClient;

    @Autowired private AdminController controller;
    @Autowired private AuditService auditService;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private SagaInstanceRepository sagaInstanceRepository;

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    private Map<String, Object> runtimeOrderPage(List<Map<String, Object>> content, long total) {
        return Map.of("data", Map.of("content", content, "totalElements", total));
    }

    @Test
    void optionalGovernanceModulesAreDisabledByDefault() {
        Map<String, Object> body = controller.moduleAvailability().getData();
        assertEquals(false, body.get("approvals"));
        assertEquals(false, body.get("compliance"));
        assertEquals(false, body.get("referentials"));
        assertEquals(false, body.get("saga"));
        assertEquals(false, body.get("channelsExtended"));
        assertEquals(false, body.get("notification"));
        assertEquals(false, body.get("myaccess"));
        assertEquals(false, body.get("socialLogin"));
        assertEquals(false, body.get("customization"));
        assertEquals(false, body.get("pspLive"));
        assertEquals(false, body.get("riskLive"));
        @SuppressWarnings("unchecked")
        Map<String, Object> modules = (Map<String, Object>) body.get("modules");
        assertEquals(false, modules.get("approvals"));
        assertEquals(false, modules.get("compliance"));
        assertEquals(false, modules.get("referentials"));
        assertEquals(false, modules.get("saga"));
        assertEquals(false, modules.get("channelsExtended"));
        assertEquals(false, modules.get("notification"));
        assertEquals(false, modules.get("myaccess"));
        assertEquals(false, modules.get("socialLogin"));
        assertEquals(false, modules.get("customization"));
        assertEquals(false, modules.get("pspLive"));
        assertEquals(false, modules.get("riskLive"));
    }

    @Test
    void serviceRegistrySummaryReportsLiveProbeSnapshotOnFirstCall() {
        when(infrastructureHealthService.probeAll()).thenReturn(Map.of(
                "admin-bff-service", Map.of("status", "UP", "source", "http-actuator"),
                "commerce-runtime", Map.of("status", "UP", "source", "http-actuator"),
                "payment-runtime", Map.of("status", "DOWN", "source", "http-actuator"),
                "integration-runtime", Map.of("status", "UNKNOWN", "source", "registry")));

        Map<String, Object> summary = controller.serviceRegistrySummary().getData();
        assertTrue(((Number) summary.get("up")).longValue() >= 2);
        assertTrue(((Number) summary.get("down")).longValue() >= 1);
        assertEquals(true, summary.get("healthSnapshotAvailable"));
        verify(infrastructureHealthService).probeAll();
        verify(infrastructureHealthService, never()).cachedSnapshot();
    }

    @Test
    void dashboardKpiUsesCommerceRuntimeOrdersInsteadOfLegacyZeroSource() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(orderServiceClient.orderSummary()).thenReturn(Map.of("data", Map.of(
                "totalOrders", 3, "pendingPaymentOrders", 1, "highRiskOrders", 0)));
        when(masterDataProjectionClient.items("care-tickets")).thenReturn(List.of());
        when(approvalAdminClient.listApprovals(0, 1000, null)).thenReturn(List.of());
        when(reconciliationAdminClient.listReconciliationRecords(0, 1000, null)).thenReturn(List.of());

        var result = controller.getDashboardKpi();
        Map<String, Object> kpi = result.getData();
        assertEquals(3L, ((Number) kpi.get("totalOrders")).longValue());
        assertEquals(1L, ((Number) kpi.get("pendingPaymentOrders")).longValue());
        verify(orderServiceClient).orderSummary();
        verify(orderAdminClient, never()).listOrdersAdmin(anyInt(), anyInt(), anyString(), anyString(), anyString());
    }

    @Test
    void legacyGovernanceWritesAreRetiredWith410AndNeverAutoApprove() {
        ResponseStatusException ffCreate = assertThrows(ResponseStatusException.class,
                () -> controller.createFeatureFlag(new AdminController.FeatureFlagDto(null, "k", "n", true, 0, "", "")));
        assertEquals(410, ffCreate.getStatusCode().value());
        ResponseStatusException ffUpdate = assertThrows(ResponseStatusException.class,
                () -> controller.updateFeatureFlag(1L, new AdminController.FeatureFlagDto(1L, "k", "n", true, 0, "", "")));
        assertEquals(410, ffUpdate.getStatusCode().value());
        ResponseStatusException ffDelete = assertThrows(ResponseStatusException.class, () -> controller.deleteFeatureFlag(1L));
        assertEquals(410, ffDelete.getStatusCode().value());

        ResponseStatusException cfgCreate = assertThrows(ResponseStatusException.class,
                () -> controller.createConfigEntry(new AdminController.ConfigEntryDto(null, "k", "v", "GLOBAL", "d", 1)));
        assertEquals(410, cfgCreate.getStatusCode().value());
        ResponseStatusException cfgUpdate = assertThrows(ResponseStatusException.class,
                () -> controller.updateConfigEntry(1L, new AdminController.ConfigEntryDto(1L, "k", "v", "GLOBAL", "d", 1)));
        assertEquals(410, cfgUpdate.getStatusCode().value());
        ResponseStatusException cfgDelete = assertThrows(ResponseStatusException.class, () -> controller.deleteConfigEntry(1L));
        assertEquals(410, cfgDelete.getStatusCode().value());

        ResponseStatusException refCreate = assertThrows(ResponseStatusException.class,
                () -> controller.createReferential(new AdminController.ReferentialDto(null, "COUNTRY", "CN", "China", "en", 1, true)));
        assertEquals(410, refCreate.getStatusCode().value());
        ResponseStatusException refUpdate = assertThrows(ResponseStatusException.class,
                () -> controller.updateReferential(1L, new AdminController.ReferentialDto(1L, "COUNTRY", "CN", "China", "en", 1, true)));
        assertEquals(410, refUpdate.getStatusCode().value());
        ResponseStatusException refDelete = assertThrows(ResponseStatusException.class, () -> controller.deleteReferential(1L));
        assertEquals(410, refDelete.getStatusCode().value());
        assertTrue(refCreate.getReason().contains("external master data"), refCreate.getReason());

        ResponseStatusException compCreate = assertThrows(ResponseStatusException.class,
                () -> controller.createComplianceRule(new AdminController.ComplianceRuleDto(null, "AGE", "Age", "age < 18", "BLOCK", true, false)));
        assertEquals(410, compCreate.getStatusCode().value());
        ResponseStatusException compUpdate = assertThrows(ResponseStatusException.class,
                () -> controller.updateComplianceRule(1L, new AdminController.ComplianceRuleDto(1L, "AGE", "Age", "age < 18", "BLOCK", true, false)));
        assertEquals(410, compUpdate.getStatusCode().value());
        ResponseStatusException compDelete = assertThrows(ResponseStatusException.class, () -> controller.deleteComplianceRule(1L));
        assertEquals(410, compDelete.getStatusCode().value());

        verifyNoInteractions(featureFlagAdminClient, configEntryAdminClient, referentialAdminClient,
                complianceRuleAdminClient, approvalAdminClient);
    }

    @Test
    void healthInfrastructureGetHasNoWorkItemSideEffect() {
        when(infrastructureHealthService.probeAll()).thenReturn(Map.of(
                "order-service", Map.of("status", "DOWN", "reason", "PROBE_FAILED", "source", "http-actuator")));

        var result = controller.healthInfrastructure();
        assertThat(result.getData()).containsKey("order-service");
        verify(workItemAdminClient, never()).createWorkItem(any());
        verify(workItemAdminClient, never()).listWorkItems(anyInt(), anyInt(), any());
    }

    @Test
    void sagaPaymentCallbackIsDisabledByDefaultWithoutMutation() {
        long before = sagaInstanceRepository.count();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.sagaPaymentCallback("ORD-CB-P0", Map.of("result", "SUCCESS")));
        assertEquals(410, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("payment-callback"));
        assertEquals(before, sagaInstanceRepository.count());
        assertThat(sagaInstanceRepository.findAll().stream()
                .noneMatch(s -> "ORD-CB-P0".equals(s.getOrderNo()))).isTrue();
    }

    @Test
    void riskReviewListsNewRuntimeStatusesAndDoesNotSynthesizeOrders() {
        UserContext.set(UserContext.builder().userId("risk-1").username("risk-1").roles(Set.of("risk_rev")).build());
        when(orderServiceClient.listOrders(0, 200, "PENDING_REVIEW")).thenReturn(runtimeOrderPage(List.of(
                Map.of("id", 11, "orderNo", "ORD-11", "status", "PENDING_REVIEW", "totalAmount", 100, "currency", "CNY")
        ), 1));
        when(orderServiceClient.listOrders(0, 200, "RISK_REVIEW")).thenReturn(runtimeOrderPage(List.of(
                Map.of("id", 12, "orderNo", "ORD-12", "status", "RISK_REVIEW", "totalAmount", 120, "currency", "CNY")
        ), 1));
        when(orderServiceClient.listOrders(0, 200, "RISK_UNAVAILABLE")).thenReturn(runtimeOrderPage(List.of(
                Map.of("id", 13, "orderNo", "ORD-13", "status", "RISK_UNAVAILABLE", "totalAmount", 130, "currency", "CNY")
        ), 1));

        var result = controller.listRiskReviewOrders(0, 10, null);
        assertEquals(3, result.getData().getTotal());
        assertThat(result.getData().getData()).extracting(AdminController.OrderDto::status)
                .containsExactlyInAnyOrder("PENDING_REVIEW", "RISK_REVIEW", "RISK_UNAVAILABLE");
        assertThat(result.getData().getData()).extracting(AdminController.OrderDto::orderNo)
                .containsExactlyInAnyOrder("ORD-11", "ORD-12", "ORD-13");
        verify(orderServiceClient).listOrders(0, 200, "PENDING_REVIEW");
        verify(orderServiceClient).listOrders(0, 200, "RISK_REVIEW");
        verify(orderServiceClient).listOrders(0, 200, "RISK_UNAVAILABLE");
        verify(orderAdminClient, never()).listOrdersAdmin(anyInt(), anyInt(), anyString(), anyString(), anyString());
    }

    @Test
    void riskDecisionNormalizesApproveAliasAndRejectsInvalid() {
        UserContext.set(UserContext.builder().userId("risk-1").username("risk-1").roles(Set.of("ops_lead")).build());
        when(orderServiceClient.riskDecision(1L, "PASS", "ok")).thenReturn(Map.of("data", Map.of(
                "id", 1, "orderNo", "ORD-1", "status", "CONFIRMED", "riskDecision", "PASS",
                "totalAmount", 10, "currency", "CNY")));
        var result = controller.riskDecision(1L, Map.of("decision", "APPROVE", "reason", "ok"));
        assertEquals("CONFIRMED", result.getData().status());
        verify(orderServiceClient).riskDecision(1L, "PASS", "ok");

        ResponseStatusException invalid = assertThrows(ResponseStatusException.class,
                () -> controller.riskDecision(2L, Map.of("decision", "MAYBE")));
        assertEquals(400, invalid.getStatusCode().value());
    }

    private com.deepcommerce.proto.approval.Approval approval(long id, String status, String requester) {
        return com.deepcommerce.proto.approval.Approval.newBuilder()
                .setId(id).setApprovalNo("AP-" + id).setType("ORDER_INTERCEPT")
                .setTargetType("ORDER").setTargetNo("ORD-" + id)
                .setRequester(requester).setStatus(status).build();
    }

    private void approver(String userId, String... roles) {
        UserContext.set(UserContext.builder()
                .userId(userId).username(userId).roles(Set.of(roles)).build());
    }

    @Test
    void approvalReviewEnforcesSoDRolesAndAllowedTransitions() {
        // Self review denied
        when(approvalAdminClient.getApproval(1L)).thenReturn(approval(1L, "OPS_REVIEW", "alice"));
        approver("alice", "ops_lead");
        ResponseStatusException self = assertThrows(ResponseStatusException.class,
                () -> controller.reviewApproval(1L, Map.of("action", "pass", "comment", "self")));
        assertEquals(403, self.getStatusCode().value());
        assertTrue(self.getReason().contains("Separation of duties"));
        verify(approvalAdminClient, never()).updateApprovalStatus(anyLong(), anyString(), anyString());

        // Wrong role for stage
        when(approvalAdminClient.getApproval(2L)).thenReturn(approval(2L, "OPS_REVIEW", "bob"));
        approver("carol", "fin");
        ResponseStatusException wrongRole = assertThrows(ResponseStatusException.class,
                () -> controller.reviewApproval(2L, Map.of("action", "pass")));
        assertEquals(403, wrongRole.getStatusCode().value());

        // Allowed transitions
        when(approvalAdminClient.getApproval(3L)).thenReturn(approval(3L, "OPS_REVIEW", "bob"));
        when(approvalAdminClient.updateApprovalStatus(3L, "FIN_REVIEW", "ok"))
                .thenReturn(approval(3L, "FIN_REVIEW", "bob"));
        approver("alice", "ops_lead");
        var opsPass = controller.reviewApproval(3L, Map.of("action", "pass", "comment", "ok"));
        assertEquals("FIN_REVIEW", opsPass.getData().status());
        verify(approvalAdminClient).updateApprovalStatus(3L, "FIN_REVIEW", "ok");

        when(approvalAdminClient.getApproval(4L)).thenReturn(approval(4L, "FIN_REVIEW", "bob"));
        when(approvalAdminClient.approve(4L, "dave", "ok")).thenReturn(approval(4L, "APPROVED", "bob"));
        approver("dave", "fin");
        var finPass = controller.reviewApproval(4L, Map.of("action", "pass", "comment", "ok"));
        assertEquals("APPROVED", finPass.getData().status());
        verify(approvalAdminClient).approve(4L, "dave", "ok");

        when(approvalAdminClient.getApproval(5L)).thenReturn(approval(5L, "FIN_REVIEW", "bob"));
        when(approvalAdminClient.reject(5L, "dave", "nope")).thenReturn(approval(5L, "REJECTED", "bob"));
        var finReject = controller.reviewApproval(5L, Map.of("action", "reject", "comment", "nope"));
        assertEquals("REJECTED", finReject.getData().status());

        // Invalid action and terminal state rejected
        when(approvalAdminClient.getApproval(6L)).thenReturn(approval(6L, "OPS_REVIEW", "bob"));
        approver("alice", "ops_lead");
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> controller.reviewApproval(6L, Map.of("action", "maybe"))).getStatusCode().value());

        when(approvalAdminClient.getApproval(7L)).thenReturn(approval(7L, "APPROVED", "bob"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> controller.reviewApproval(7L, Map.of("action", "pass"))).getStatusCode().value());

        // Direct approve/reject also enforces SoD
        when(approvalAdminClient.getApproval(8L)).thenReturn(approval(8L, "PENDING", "alice"));
        approver("alice", "ops_lead");
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> controller.approve(8L, Map.of("comment", "self"))).getStatusCode().value());
    }

    @Test
    void auditListSupportsCombinedFiltersAndBothPageContracts() {
        AuditLog l1 = new AuditLog();
        l1.setEntityType("ORDER");
        l1.setEntityId("P0-AUD-1");
        l1.setOperator("alice-p0-filter");
        l1.setAction("UPDATE");
        l1.setResult("SUCCESS");
        l1.setBeforeSnapshot("{\"password\":\"secret-value\"}");
        auditService.record(l1);

        AuditLog l2 = new AuditLog();
        l2.setEntityType("ORDER");
        l2.setEntityId("P0-AUD-1");
        l2.setOperator("bob-p0-filter");
        l2.setAction("DELETE");
        l2.setResult("SUCCESS");
        auditService.record(l2);

        AuditLog l3 = new AuditLog();
        l3.setEntityType("PAYMENT");
        l3.setEntityId("P0-AUD-1");
        l3.setOperator("alice-p0-filter");
        l3.setAction("UPDATE");
        l3.setResult("SUCCESS");
        auditService.record(l3);

        UserContext.set(UserContext.builder().userId("auditor").username("auditor").roles(Set.of("auditor")).build());
        var result = controller.listAuditLogs("ORDER", "P0-AUD-1", "alice-p0-filter", "UPDATE",
                null, "2000-01-01", "2999-12-31", 0, 10);
        var page = result.getData();
        assertEquals(1, page.data().size());
        assertEquals(1, page.total());
        assertEquals(1, page.content().size());
        assertEquals(1, page.totalElements());
        assertTrue(page.hasNext() == false);
        assertFalse(page.data().get(0).getBeforeSnapshot().contains("secret-value"));
        assertTrue(page.data().get(0).getBeforeSnapshot().contains("[REDACTED]"));

        // Invalid date fails explicitly instead of returning empty
        ResponseStatusException badDate = assertThrows(ResponseStatusException.class,
                () -> controller.listAuditLogs(null, null, null, null, null, "not-a-date", null, 0, 10));
        assertEquals(400, badDate.getStatusCode().value());

        var export = controller.exportAuditLogs("ORDER", "P0-AUD-1", "alice-p0-filter", "UPDATE",
                null, "2000-01-01", "2999-12-31");
        String csv = String.valueOf(export.getData().get("csv"));
        assertTrue(csv.contains("P0-AUD-1"));
        assertTrue(csv.contains("alice-p0-filter"));
        assertThat(auditLogRepository.findAll().stream()
                .anyMatch(a -> "AUDIT_LOG".equals(a.getEntityType()) && "EXPORT".equals(a.getAction()))).isTrue();
    }

    @Test
    void campaignListDoesNotSynthesizePerformanceMetricsOrLuxuryMetadata() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(masterDataProjectionClient.items("campaigns")).thenReturn(List.of(
            Map.of("id", 99, "code", "CMP-99", "name", "Spring Preview", "status", "ACTIVE")));
        var result = controller.listCampaigns(0, 10, null, null, null, null, null);
        var dto = result.getData().getData().get(0);
        assertNull(dto.gmv());
        assertNull(dto.roi());
        assertNull(dto.campaignType());
        assertNull(dto.accessType());
        assertNull(dto.campaignManager());
        verifyNoInteractions(catalogServiceClient, customerServiceClient, storeAdminClient, campaignServiceClient);
    }

    @Test
    void campaignAndCareTicketProjectionMapsExternalSourceFieldsOnly() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(masterDataProjectionClient.items("campaigns")).thenReturn(List.of(
            Map.of("_sourceId", "9001", "code", "CMP-9001", "name", "Projected", "campaignType", "PREVIEW",
                "accessType", "VIP", "approvalStage", "PUBLISHED", "channels", "web,retail")));
        var campaign = controller.listCampaigns(0, 10, null, null, null, null, null).getData().getData().get(0);
        assertEquals(9001L, campaign.id());
        assertEquals("PREVIEW", campaign.campaignType());
        assertNull(campaign.gmv());
        assertNull(campaign.appointmentCount());

        when(masterDataProjectionClient.items("care-tickets")).thenReturn(List.of(
            Map.of("_sourceId", "501", "ticketNo", "TKT-501", "orderNo", "ORD-1", "status", "Open"),
            Map.of("_sourceId", "502", "ticketNo", "TKT-502", "orderNo", "ORD-2", "status", "Closed")));
        var tickets = controller.listCareTickets(0, 10, "Open", null).getData();
        assertEquals(1, tickets.getTotal());
        assertEquals("TKT-501", tickets.getData().get(0).ticketNo());
        assertEquals(501L, tickets.getData().get(0).id());

        ResponseStatusException careCreate = assertThrows(ResponseStatusException.class,
            () -> controller.createCareTicket(new AdminController.CareTicketDto(null, "TKT", "ORD-1", "C1",
                "Return", "Open", "P2", "Subject", "Desc", "ops", null, null, null, null)));
        assertEquals(410, careCreate.getStatusCode().value());
        ResponseStatusException careUpdate = assertThrows(ResponseStatusException.class,
            () -> controller.updateCareTicket(1L, new AdminController.CareTicketDto(1L, "TKT", "ORD-1", "C1",
                "Return", "Open", "P2", "Subject", "Desc", "ops", null, null, null, null)));
        assertEquals(410, careUpdate.getStatusCode().value());
        verifyNoInteractions(careTicketAdminClient);
    }

    @Test
    void unavailablePaymentRuntimeReturns503InsteadOfFakeEmptyPage() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(paymentServiceClient.listPayments(0, 10, null, null)).thenReturn(null);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
            () -> controller.listPayments(0, 10, null, null));
        assertEquals(503, ex.getStatusCode().value());
        assertTrue(ex.getReason().contains("Payment Runtime"));
    }

    @Test
    void externalMasterAndCampaignWritesAreRetiredWith410() {
        ResponseStatusException product = assertThrows(ResponseStatusException.class,
            () -> controller.createProduct(new AdminController.ProductDto(null, "SKU", "Item", "cat", 10, "ACTIVE",
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null)));
        assertEquals(410, product.getStatusCode().value());
        ResponseStatusException customer = assertThrows(ResponseStatusException.class,
            () -> controller.createCustomer(new AdminController.CustomerDto(null, "C1", "Client", "1", "a@b.c", "GOLD", "ACTIVE", "S1")));
        assertEquals(410, customer.getStatusCode().value());
        ResponseStatusException store = assertThrows(ResponseStatusException.class,
            () -> controller.createStore(new AdminController.StoreDto(null, "B1", "S1", "C1", "Store", "CN", "SH", "Addr",
                true, false, "", "", 0, 0, 1, true)));
        assertEquals(410, store.getStatusCode().value());
        ResponseStatusException campaign = assertThrows(ResponseStatusException.class,
            () -> controller.createCampaign(new AdminController.CampaignDto(null, "CMP", "Campaign", "PERCENTAGE", 10, "DRAFT", null, null, false, null, null, null, null, null, null, null, "DRAFT", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null)));
        assertEquals(410, campaign.getStatusCode().value());
        verifyNoInteractions(catalogServiceClient, customerServiceClient, campaignServiceClient, storeAdminClient);
    }

    @Test
    void unavailableExternalMasterSourcesReturn503InsteadOfFakeEmptyLists() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(masterDataProjectionClient.items("products")).thenReturn(null);
        when(masterDataProjectionClient.items("customers")).thenReturn(null);
        when(masterDataProjectionClient.items("stores")).thenReturn(null);
        when(masterDataProjectionClient.items("campaigns")).thenReturn(null);
        when(masterDataProjectionClient.items("care-tickets")).thenReturn(null);
        assertEquals(503, assertThrows(ResponseStatusException.class,
            () -> controller.listProducts(0, 10, null, null)).getStatusCode().value());
        assertEquals(503, assertThrows(ResponseStatusException.class,
            () -> controller.listCustomers(0, 10, null, null)).getStatusCode().value());
        assertEquals(503, assertThrows(ResponseStatusException.class,
            () -> controller.listCampaigns(0, 10, null, null, null, null, null)).getStatusCode().value());
        assertEquals(503, assertThrows(ResponseStatusException.class,
            () -> controller.listCareTickets(0, 10, null, null)).getStatusCode().value());
        assertEquals(503, assertThrows(ResponseStatusException.class,
            () -> controller.listStores(0, 10, null)).getStatusCode().value());
    }

    @Test
    void approvalListFailureIsPropagatedInsteadOfReturningFakeEmptyPage() {
        when(approvalAdminClient.listApprovals(anyInt(), anyInt(), any()))
                .thenThrow(new ExternalDependencyUnavailableException("Approval service", "connection refused"));
        assertThrows(ExternalDependencyUnavailableException.class,
                () -> controller.listApprovals(0, 10, null, null, null));
        assertThrows(ExternalDependencyUnavailableException.class, () -> controller.approvalSummary());
    }

    @Test
    void approvalSummaryAndTypeFilterWorkOnRealProjection() {
        UserContext.set(UserContext.builder().userId("admin").roles(Set.of("sys_admin")).build());
        when(approvalAdminClient.listApprovals(anyInt(), anyInt(), any())).thenReturn(List.of(
                approval(1L, "PENDING", "alice"),
                approval(2L, "OPS_REVIEW", "bob"),
                approval(3L, "APPROVED", "carol")));
        var summary = controller.approvalSummary().getData();
        assertEquals(3L, ((Number) summary.get("total")).longValue());
        assertEquals(2L, ((Number) summary.get("pendingTotal")).longValue());
        var filtered = controller.listApprovals(0, 10, null, "ORDER_INTERCEPT", "AP-2").getData();
        assertEquals(1, filtered.getTotal());
        assertEquals("AP-2", filtered.getData().get(0).approvalNo());
    }
}
