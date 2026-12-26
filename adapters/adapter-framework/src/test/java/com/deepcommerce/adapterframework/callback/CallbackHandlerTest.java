package com.deepcommerce.adapterframework.callback;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CallbackHandlerTest {

    private static final String TENANT = "maison-a";
    private static final String BODY = "{\"orderNo\":\"ORD-1001\",\"status\":\"PAID\"}";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-19T00:00:00Z"), ZoneOffset.UTC);

    private MessageAuditRepository auditRepository;
    private OutboxEventRepository outboxRepository;
    private IntegrationCallbackRepository callbackRepository;
    private ObjectMapper objectMapper;
    private TestCallbackHandler handler;

    @BeforeEach
    void setUp() {
        auditRepository = mock(MessageAuditRepository.class);
        outboxRepository = mock(OutboxEventRepository.class);
        callbackRepository = mock(IntegrationCallbackRepository.class);
        objectMapper = new ObjectMapper();
        when(auditRepository.findByTenantIdAndVendorAndDirectionAndCreatedAtAfter(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(callbackRepository.existsByTenantIdAndVendorAndBizKeyAndPayloadHash(any(), any(), any(), any()))
                .thenReturn(false);
        handler = new TestCallbackHandler(auditRepository, outboxRepository, objectMapper,
                callbackRepository, "integration-test", true, CLOCK, Set.of("127.0.0.1"));
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void acceptsValidCallbackAndWritesTenantScopedAuditAndOutbox() throws Exception {
        handler.handle(TENANT, BODY, "valid-signature", "1700000000", "127.0.0.1");

        ArgumentCaptor<IntegrationCallback> claimCaptor = ArgumentCaptor.forClass(IntegrationCallback.class);
        verify(callbackRepository).saveAndFlush(claimCaptor.capture());
        IntegrationCallback claim = claimCaptor.getValue();
        assertEquals(TENANT, claim.getTenantId());
        assertEquals("testvendor", claim.getVendor());
        assertEquals("ORD-1001", claim.getBizKey());
        assertEquals(CallbackHandler.sha256Hex(BODY), claim.getPayloadHash());
        assertEquals("ACCEPTED", claim.getOutcome());

        ArgumentCaptor<MessageAudit> auditCaptor = ArgumentCaptor.forClass(MessageAudit.class);
        verify(auditRepository).save(auditCaptor.capture());
        MessageAudit audit = auditCaptor.getValue();
        assertEquals(TENANT, audit.getTenantId());
        assertEquals("testvendor", audit.getVendor());
        assertEquals("IN", audit.getDirection());
        assertEquals("ORD-1001", audit.getBizKey());
        assertEquals("test.order.updated", audit.getOperation());
        assertEquals(BODY, audit.getPayload());
        assertEquals(CallbackHandler.sha256Hex(BODY), audit.getPayloadHash());
        assertEquals("SUCCESS", audit.getStatus());

        ArgumentCaptor<OutboxEvent> eventCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(eventCaptor.capture());
        OutboxEvent event = eventCaptor.getValue();
        assertEquals(TENANT, event.getTenantId());
        assertEquals("integration-test", event.getSourceService());
        assertNotNull(UUID.fromString(event.getEventId()));
        assertEquals("test.order.updated", event.getAggregateType());
        assertEquals("ORD-1001", event.getAggregateId());
        assertEquals("test.order.updated", event.getEventType());
        assertEquals("testvendor.test.order.updated", event.getDestination());
        assertNotNull(event.getTraceId());
        JsonNode payload = objectMapper.readTree(event.getPayload());
        assertEquals("ORD-1001", payload.get("orderNo").asText());
        assertEquals("PAID", payload.get("status").asText());
        assertEquals("testvendor", payload.get("vendor").asText());
    }

    @Test
    void rejectsInvalidSignatureAndAuditsRejectionWithoutOutbox() {
        handler.signatureValid = false;

        assertThrows(DcException.class,
                () -> handler.handle(TENANT, BODY, "bad-signature", "1700000000", "127.0.0.1"));

        ArgumentCaptor<MessageAudit> auditCaptor = ArgumentCaptor.forClass(MessageAudit.class);
        verify(auditRepository).save(auditCaptor.capture());
        MessageAudit audit = auditCaptor.getValue();
        assertEquals(TENANT, audit.getTenantId());
        assertEquals("REJECTED", audit.getStatus());
        assertEquals(CallbackHandler.sha256Hex(BODY), audit.getPayloadHash());
        verifyNoInteractions(outboxRepository);
        verify(callbackRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsMissingTenantWhenEnforcedAndAuditsRejection() {
        assertThrows(DcException.class,
                () -> handler.handle(null, BODY, "valid-signature", "1700000000", "127.0.0.1"));

        ArgumentCaptor<MessageAudit> auditCaptor = ArgumentCaptor.forClass(MessageAudit.class);
        verify(auditRepository).save(auditCaptor.capture());
        assertEquals("REJECTED", auditCaptor.getValue().getStatus());
        assertNull(auditCaptor.getValue().getTenantId());
        verifyNoInteractions(outboxRepository);
    }

    @Test
    void rejectsMalformedTenantAndDisallowedIp() {
        assertThrows(DcException.class,
                () -> handler.handle("bad tenant!", BODY, "valid-signature", "1700000000", "127.0.0.1"));
        assertThrows(DcException.class,
                () -> handler.handle(TENANT, BODY, "valid-signature", "1700000000", "10.0.0.9"));

        verify(auditRepository, times(2)).save(any(MessageAudit.class));
        verifyNoInteractions(outboxRepository);
    }

    @Test
    void ignoresDuplicateCallbackWithinTenantBeforeWritingAuditOrOutbox() {
        when(callbackRepository.existsByTenantIdAndVendorAndBizKeyAndPayloadHash(
                eq(TENANT), eq("testvendor"), eq("ORD-1001"), eq(CallbackHandler.sha256Hex(BODY))))
                .thenReturn(true);

        handler.handle(TENANT, BODY, "valid-signature", "1700000000", "127.0.0.1");

        verify(auditRepository, never()).save(any());
        verify(callbackRepository, never()).saveAndFlush(any());
        verifyNoInteractions(outboxRepository);
    }

    @Test
    void ignoresDuplicateDetectedFromTenantScopedAudit() {
        MessageAudit existing = new MessageAudit();
        existing.setTenantId(TENANT);
        existing.setVendor("testvendor");
        existing.setDirection("IN");
        existing.setBizKey("ORD-1001");
        existing.setPayload(BODY);
        existing.setPayloadHash(CallbackHandler.sha256Hex(BODY));
        existing.setStatus("SUCCESS");
        when(auditRepository.findByTenantIdAndVendorAndDirectionAndCreatedAtAfter(
                eq(TENANT), eq("testvendor"), eq("IN"), any())).thenReturn(List.of(existing));

        handler.handle(TENANT, BODY, "valid-signature", "1700000000", "127.0.0.1");

        verify(auditRepository).findByTenantIdAndVendorAndDirectionAndCreatedAtAfter(
                eq(TENANT), eq("testvendor"), eq("IN"), any());
        verify(auditRepository, never()).save(any());
        verifyNoInteractions(outboxRepository);
    }

    @Test
    void treatsIdempotencyUniqueConstraintViolationAsDuplicate() {
        when(callbackRepository.saveAndFlush(any()))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        handler.handle(TENANT, BODY, "valid-signature", "1700000000", "127.0.0.1");

        verify(auditRepository, never()).save(any());
        verifyNoInteractions(outboxRepository);
    }

    @Test
    void legacyHandleUsesTenantFromTraceContext() {
        TraceContext.setTenantId("tenant-from-context");

        handler.handle(BODY, "valid-signature", "127.0.0.1");

        ArgumentCaptor<MessageAudit> auditCaptor = ArgumentCaptor.forClass(MessageAudit.class);
        verify(auditRepository).save(auditCaptor.capture());
        assertEquals("tenant-from-context", auditCaptor.getValue().getTenantId());
        verify(outboxRepository).save(any(OutboxEvent.class));
    }

    private static final class TestCallbackHandler extends CallbackHandler {

        private boolean signatureValid = true;
        private final Set<String> allowedIps;

        private TestCallbackHandler(MessageAuditRepository auditRepository,
                                    OutboxEventRepository outboxRepository,
                                    ObjectMapper objectMapper,
                                    IntegrationCallbackRepository callbackRepository,
                                    String sourceService,
                                    boolean tenantRequired,
                                    Clock clock,
                                    Set<String> allowedIps) {
            super(auditRepository, outboxRepository, objectMapper, callbackRepository,
                    sourceService, tenantRequired, clock);
            this.allowedIps = allowedIps;
        }

        @Override
        protected String vendor() {
            return "testvendor";
        }

        @Override
        protected boolean verifySignature(String body, String signature) {
            return signatureValid;
        }

        @Override
        protected boolean verifySignature(String body, String signature, String timestamp) {
            return signatureValid;
        }

        @Override
        protected Set<String> allowedIps() {
            return allowedIps;
        }

        @Override
        protected String extractBizKey(Map<String, Object> payload) {
            return String.valueOf(payload.get("orderNo"));
        }

        @Override
        protected String mapToEventType(Map<String, Object> payload) {
            return "test.order.updated";
        }

        @Override
        protected Map<String, Object> normalizePayload(Map<String, Object> payload) {
            Map<String, Object> normalized = new LinkedHashMap<>(payload);
            normalized.putIfAbsent("vendor", vendor());
            return normalized;
        }
    }
}
