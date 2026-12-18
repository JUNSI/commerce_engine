package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.CrmProxyController;
import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdapterPrivacyTest {
    private static final String PRIVATE = "synthetic-private-marker";
    private final AuditService audits = mock(AuditService.class);
    private final AdapterRepository adapters = mock(AdapterRepository.class);
    private final CallLogRepository logs = mock(CallLogRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
        UserContext.clear();
    }

    @Test
    void historicalPathsAndUnknownMethodsCannotReachTechnicalViews() {
        var converter = new CallLog.VerbConverter();
        assertThat(converter.convertToEntityAttribute("GET /customers/" + PRIVATE)).isEqualTo("GET");
        assertThat(converter.convertToDatabaseColumn("POST /orders/" + PRIVATE)).isEqualTo("POST");
        assertThat(converter.convertToEntityAttribute("GET\n" + PRIVATE)).isEqualTo("UNKNOWN");
        assertThat(converter.convertToEntityAttribute(null)).isEqualTo("UNKNOWN");
        assertThat(CallLog.class.getDeclaredFields()).extracting(java.lang.reflect.Field::getName)
                .doesNotContain("requestBody", "responseBody", "errorMessage", "requestId");
    }

    @Test
    void preservesStatusAndDurationWithoutStoringTheTarget() throws Exception {
        var log = CallLog.metric("fixture", "CRM", "PATCH /private/" + PRIVATE, true, 127);
        assertThat(log.getStatus()).isEqualTo("SUCCESS");
        assertThat(log.getDurationMs()).isEqualTo(127);
        assertThat(log.getMethod()).isEqualTo("PATCH");
        assertThat(mapper.writeValueAsString(log)).doesNotContain(PRIVATE);
        assertThat(CallLog.metric("fixture", "CRM", "GET", false, Long.MAX_VALUE).getDurationMs())
                .isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void historicalAuditSnapshotsAndFreeFormRequestMetadataAreNotSerialized() throws Exception {
        var entry = new AuditLog();
        entry.setAction("syncContact");
        entry.setBeforeSnapshot(PRIVATE);
        entry.setAfterSnapshot(PRIVATE);
        entry.setUserAgent(PRIVATE);
        entry.setRequestPath("/private/" + PRIVATE);
        entry.setIpAddress(PRIVATE);
        assertThat(mapper.writeValueAsString(entry)).contains("syncContact").doesNotContain(PRIVATE);
        entry.setId(42L);
        entry.setOperator(PRIVATE);
        assertThat(entry.toString()).isEqualTo("AuditLog(id=42)");
        assertThat(entry.getBeforeSnapshot()).isEqualTo(PRIVATE);
    }

    @Test
    void crmFailureKeepsOnlyMetricsAndAuditsTheHandlerWithoutPayloads() throws Exception {
        var adapter = new Adapter();
        adapter.setEndpointUrl("invalid-scheme://fixture.invalid");
        when(adapters.findByVendor("fixture")).thenReturn(Optional.of(adapter));
        controller().syncContact("fixture", Map.of("customerId", "fixture", "profileData", PRIVATE));
        var saved = ArgumentCaptor.forClass(CallLog.class);
        verify(logs).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("FAILED");
        assertThat(mapper.writeValueAsString(saved.getValue())).doesNotContain(PRIVATE);
        assertAudit("RETURNED");
    }

    @Test
    void thrownFailuresKeepTheirOutcomeWithoutSavingRequestHeadersOrArguments() {
        when(adapters.findByVendor("fixture")).thenReturn(Optional.empty());
        var controller = controller();
        assertThatThrownBy(() -> controller.syncContact("fixture", Map.of("customerId", "fixture", "profileData", PRIVATE)))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(logs);
        assertAudit("FAIL");
    }

    @Test
    void deniedDiagnosticDoesNotCaptureCallerPayloadOrHeaders() {
        var diagnostics = new AdapterDiagnostics(new org.springframework.mock.env.MockEnvironment(),
                new org.springframework.beans.factory.support.StaticListableBeanFactory()
                        .getBeanProvider(org.springframework.boot.ssl.SslBundles.class), mapper, java.util.Optional.empty());
        var controller = controller("test-interface", diagnostics);
        UserContext.get().setRoles(java.util.Set.of("sys_admin"));
        UserContext.get().setActiveTransactionScope(com.deepcommerce.platform.ownership.TransactionScope.builder()
                .tenantId("T").maisonId("A").marketId("CN").sellingEntityId("seller").build());
        UserContext.get().setChannelScope(java.util.Set.of("WEB"));
        assertThatThrownBy(() -> controller.testInterface("fixture", Map.of("requestBody", PRIVATE,
                "headers", Map.of("Authorization", PRIVATE)))).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatusCode().value()).isEqualTo(400));
        verifyNoInteractions(adapters, logs);
        assertAudit("FAIL", "test-interface");
    }

    private CrmProxyController controller() {
        return controller("sync-contact", null);
    }

    private CrmProxyController controller(String operation, AdapterDiagnostics diagnostics) {
        var request = new MockHttpServletRequest("POST", "/actual/" + PRIVATE);
        request.addHeader("X-Admin-User", PRIVATE);
        request.addHeader("User-Agent", PRIVATE);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/crm/{vendor}/" + operation);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        UserContext.set(UserContext.builder().userId("fixture-actor").build());
        var mappings = mock(FieldMappingRepository.class);
        when(mappings.findByVendor("fixture")).thenReturn(List.of());
        var messages = new StaticMessageSource();
        messages.addMessage("error.crm.adapterNotFound", java.util.Locale.getDefault(), "Unknown adapter");
        var interfaces = mock(AdapterInterfaceRepository.class);
        var contract = new AdapterInterface();
        contract.setInterfaceCode("syncContact");
        contract.setPath("/contacts/{customerId}");
        when(interfaces.findByAdapterVendor("fixture")).thenReturn(List.of(contract));
        var target = new CrmProxyController(messages, adapters, mappings, logs,
                mock(CrmSyncRecordRepository.class), mock(CrmSegmentRepository.class),
                interfaces, new FieldMappingTransformer(), mapper, diagnostics, null);
        var factory = new AspectJProxyFactory(target);
        factory.addAspect(new AuditAspect(audits, mapper));
        return factory.getProxy();
    }

    private void assertAudit(String outcome) {
        assertAudit(outcome, "sync-contact");
    }

    private void assertAudit(String outcome, String operation) {
        var saved = ArgumentCaptor.forClass(AuditLog.class);
        verify(audits).record(saved.capture());
        var audit = saved.getValue();
        assertThat(audit.getResult()).isEqualTo(outcome);
        assertThat(audit.getOperator()).isEqualTo("fixture-actor");
        assertThat(audit.getRequestPath()).isEqualTo("/crm/{vendor}/" + operation);
        assertThat(audit.getBeforeSnapshot()).isNull();
        assertThat(audit.getAfterSnapshot()).isNull();
        assertThat(audit.toString()).doesNotContain(PRIVATE);
    }
}
