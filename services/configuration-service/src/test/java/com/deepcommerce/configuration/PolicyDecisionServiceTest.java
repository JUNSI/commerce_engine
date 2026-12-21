package com.deepcommerce.configuration;

import com.deepcommerce.configuration.application.service.PolicyDecisionService;
import com.deepcommerce.configuration.application.service.PolicyReleaseService;
import com.deepcommerce.configuration.application.service.WorkspaceService;
import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PolicyDecisionServiceTest {

    @Mock PolicyReleaseService policyReleaseService;
    @Mock PolicyReleaseRepository policyReleaseRepository;
    @Mock WorkspaceService workspaceService;

    PolicyDecisionService service;

    private static final String ACTIVE_CONTENT = """
        {
          "payment": {"allowedMethods":["ALIPAY"],"maxAmount":100000,"currency":"CNY",
            "channels":{"web":true,"crc":true,"retail":false}},
          "discount": {"tiers":{"gold":0.10},"channels":["web"],"maxRate":0.20,"retailAllowed":false}
        }
        """;

    private static final String DRAFT_CONTENT = """
        {
          "payment": {"allowedMethods":["ALIPAY"],"maxAmount":100000,"currency":"CNY",
            "channels":{"web":true,"crc":true,"retail":false}},
          "discount": {"tiers":{"gold":0.15},"channels":["web","crc"],"maxRate":0.20,"retailAllowed":false}
        }
        """;

    @BeforeEach
    void setUp() {
        service = new PolicyDecisionService(policyReleaseService, policyReleaseRepository,
            workspaceService, new ObjectMapper());
    }

    private PolicyRelease release(String releaseNo, String content) {
        PolicyRelease release = new PolicyRelease();
        release.setReleaseNo(releaseNo);
        release.setTenantId("maison-a");
        release.setMaisonId("maison-a");
        release.setStatus("ACTIVE");
        release.setContentJson(content);
        release.setContentHash("hash-" + releaseNo);
        return release;
    }

    private PolicyDecisionService.DecisionRequest request() {
        PolicyDecisionService.DecisionRequest request = new PolicyDecisionService.DecisionRequest();
        request.setTenantId("maison-a");
        request.setMaisonId("maison-a");
        request.setChannel("web");
        request.setCustomerTier("gold");
        request.setRegion("CN");
        request.setCurrency("CNY");
        request.setPrice(new BigDecimal("1000.00"));
        request.setQuantity(1);
        return request;
    }

    @Test
    void evaluatesActiveReleaseDeterministicallyWithoutSideEffects() {
        when(policyReleaseService.findActive("maison-a", "maison-a", null, null))
            .thenReturn(Optional.of(release("REL-1", ACTIVE_CONTENT)));

        Map<String, Object> first = service.evaluate(request(), "maison-a");
        Map<String, Object> second = service.evaluate(request(), "maison-a");

        assertEquals(true, first.get("eligible"));
        assertEquals("REL-1", first.get("policyReleaseId"));
        assertEquals(0.10, first.get("discountRate"));
        assertEquals(new BigDecimal("900.00"), first.get("finalPrice"));
        assertEquals(first.get("eligible"), second.get("eligible"));
        assertEquals(first.get("finalPrice"), second.get("finalPrice"));
        assertEquals(first.get("policyReleaseId"), second.get("policyReleaseId"));
    }

    @Test
    void compareEvaluatesBaselineAgainstDraftAndReportsDifferences() {
        when(policyReleaseService.findActive("maison-a", "maison-a", null, null))
            .thenReturn(Optional.of(release("REL-1", ACTIVE_CONTENT)));
        when(policyReleaseRepository.findByReleaseNo("REL-2"))
            .thenReturn(Optional.of(release("REL-2", DRAFT_CONTENT)));

        PolicyDecisionService.DecisionRequest request = request();
        request.setPreviewReleaseNo("REL-2");
        Map<String, Object> comparison = service.compare(request, "maison-a");

        @SuppressWarnings("unchecked")
        Map<String, Object> baseline = (Map<String, Object>) comparison.get("baseline");
        @SuppressWarnings("unchecked")
        Map<String, Object> draft = (Map<String, Object>) comparison.get("draft");
        assertEquals("REL-1", baseline.get("policyReleaseId"));
        assertEquals("REL-2", draft.get("policyReleaseId"));
        assertEquals(new BigDecimal("900.00"), baseline.get("finalPrice"));
        assertEquals(new BigDecimal("850.00"), draft.get("finalPrice"));
        assertEquals(true, draft.get("simulation"));
        assertEquals("NONE", comparison.get("sideEffects"));
        assertNotNull(comparison.get("differences"));
    }

    @Test
    void rejectsChannelDisabledByPolicyAndMissingCurrencyMatch() {
        when(policyReleaseService.findActive("maison-a", "maison-a", null, null))
            .thenReturn(Optional.of(release("REL-1", ACTIVE_CONTENT)));
        PolicyDecisionService.DecisionRequest retail = request();
        retail.setChannel("retail");
        Map<String, Object> result = service.evaluate(retail, "maison-a");
        assertEquals(false, result.get("eligible"));
        assertTrue(String.valueOf(result.get("reason")).contains("disabled"));

        PolicyDecisionService.DecisionRequest usd = request();
        usd.setCurrency("USD");
        Map<String, Object> currencyResult = service.evaluate(usd, "maison-a");
        assertEquals(false, currencyResult.get("eligible"));
        assertTrue(String.valueOf(currencyResult.get("reason")).contains("Currency"));
    }

    @Test
    void evaluatesAndComparesUnsavedInlinePreviewWithoutPersistingRelease() {
        when(policyReleaseService.findActive("maison-a", "maison-a", null, null))
            .thenReturn(Optional.of(release("REL-1", ACTIVE_CONTENT)));
        PolicyDecisionService.DecisionRequest inline = request();
        inline.setPreviewContentJson(DRAFT_CONTENT);

        Map<String, Object> preview = service.evaluate(inline, "maison-a");
        assertEquals("UNSAVED_DRAFT", preview.get("policyReleaseId"));
        assertEquals("INLINE_PREVIEW", preview.get("source"));
        assertEquals(true, preview.get("simulation"));
        assertEquals(0.15, preview.get("discountRate"));
        assertEquals(new BigDecimal("850.00"), preview.get("finalPrice"));

        Map<String, Object> comparison = service.compare(inline, "maison-a");
        @SuppressWarnings("unchecked")
        Map<String, Object> baseline = (Map<String, Object>) comparison.get("baseline");
        @SuppressWarnings("unchecked")
        Map<String, Object> draft = (Map<String, Object>) comparison.get("draft");
        assertEquals("REL-1", baseline.get("policyReleaseId"));
        assertEquals("UNSAVED_DRAFT", draft.get("policyReleaseId"));
        assertEquals(new BigDecimal("900.00"), baseline.get("finalPrice"));
        assertEquals(new BigDecimal("850.00"), draft.get("finalPrice"));
        assertEquals("NONE", comparison.get("sideEffects"));
    }

    @Test
    void rejectsGroupWorkspaceCommercialPolicyEvaluation() {
        PolicyDecisionService.DecisionRequest group = request();
        group.setTenantId("group");
        assertThrows(DcException.class, () -> service.evaluate(group, "group"));
    }
}
