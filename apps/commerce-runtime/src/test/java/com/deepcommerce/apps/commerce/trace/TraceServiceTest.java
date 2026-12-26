package com.deepcommerce.apps.commerce.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceServiceTest {

    @Mock TraceEventRepository repository;
    @Mock TraceEventReferenceRepository referenceRepository;

    @Test
    void redactsSecretsPersonalDataAndCardNumbersBeforePersistence() throws Exception {
        when(repository.save(any(TraceEvent.class))).thenAnswer(inv -> {
            TraceEvent event = inv.getArgument(0);
            event.setId(99L);
            return event;
        });
        TraceService service = new TraceService(repository, referenceRepository, new ObjectMapper());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderNo", "ORD-1");
        details.put("policyReleaseId", "REL-1");
        details.put("authorization", "Bearer super-secret-token");
        details.put("customerEmail", "alice@example.com");
        details.put("phone", "13800138000");
        details.put("cardNumber", "4111111111111111");
        details.put("message", "contact alice@example.com card 4111111111111111 token=abc");
        details.put("nested", Map.of("password", "p@ss", "safeKey", "safe-value"));

        service.record("maison-a", "ORD-1", "commerce-runtime", "Order", "order", "success", "msg", details);

        ArgumentCaptor<TraceEvent> captor = ArgumentCaptor.forClass(TraceEvent.class);
        verify(repository).save(captor.capture());
        verify(referenceRepository).saveAll(any());
        String json = captor.getValue().getDetailsJson();
        assertThat(json).contains("ORD-1", "REL-1", "safe-value");
        assertThat(json).doesNotContain("super-secret-token", "alice@example.com", "13800138000",
            "4111111111111111", "p@ss");
        assertThat(json).contains("[REDACTED]");
    }

    @Test
    void outcomeHandlesRiskRejectedAndStaleAllowedActions() {
        TraceEvent rejected = new TraceEvent();
        rejected.setId(1L);
        rejected.setEventKey("evt-1");
        rejected.setTenantId("maison-a");
        rejected.setTraceId("trace-1");
        rejected.setReferenceId("ORD-1");
        rejected.setSource("commerce-runtime");
        rejected.setStage("Order");
        rejected.setStageKey("order");
        rejected.setStatus("rejected");
        rejected.setMessage("Order rejected by risk");
        rejected.setDetailsJson("{\"orderNo\":\"ORD-1\",\"allowedActions\":[\"SAVE_BASKET\"]}");
        rejected.setOccurredAt(java.time.LocalDateTime.now());

        when(repository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc("maison-a", "ORD-1"))
            .thenReturn(List.of(rejected));

        TraceService service = new TraceService(repository, referenceRepository, new ObjectMapper());
        Map<String, Object> result = service.query("maison-a", "ORD-1");
        Map<String, Object> outcome = (Map<String, Object>) result.get("outcome");
        assertThat(outcome.get("type")).isEqualTo("failure");
        assertThat((List<?>) outcome.get("allowedActions")).isEmpty();
        assertThat(result.get("found")).isEqualTo(true);
    }

    @Test
    void legacyDetailsFallbackMatchesExactQuotedReferenceOnly() {
        TraceEvent exact = event(1L, "evt-1", "ORD-1", "{\"orderNo\":\"ORD-1\",\"allowedActions\":[\"SAVE_BASKET\"]}", "success");
        TraceEvent other = event(2L, "evt-2", "ORD-10", "{\"orderNo\":\"ORD-10\"}", "success");
        when(repository.findByTenantIdAndDetailsJsonContainingOrderByOccurredAtAsc("maison-a", "ORD-1"))
            .thenReturn(List.of(exact, other));
        TraceService service = new TraceService(repository, referenceRepository, new ObjectMapper());
        Map<String, Object> result = service.query("maison-a", "ORD-1");
        assertThat((List<?>) result.get("events")).hasSize(1);
        Map<String, Object> outcome = (Map<String, Object>) result.get("outcome");
        assertThat(outcome.get("type")).isEqualTo("success");
        assertThat((List<?>) outcome.get("allowedActions")).isEmpty();
    }

    @Test
    void pendingReviewIsNotReportedAsSuccess() {
        TraceEvent pending = event(1L, "evt-1", "ORD-2", "{\"orderNo\":\"ORD-2\"}", "pending_review");
        when(repository.findByTenantIdAndReferenceIdOrderByOccurredAtAsc("maison-a", "ORD-2"))
            .thenReturn(List.of(pending));
        TraceService service = new TraceService(repository, referenceRepository, new ObjectMapper());
        Map<String, Object> result = service.query("maison-a", "ORD-2");
        Map<String, Object> outcome = (Map<String, Object>) result.get("outcome");
        assertThat(outcome.get("type")).isEqualTo("pending");
        assertThat((List<?>) outcome.get("allowedActions")).isEmpty();
    }

    private TraceEvent event(Long id, String key, String reference, String detailsJson, String status) {
        TraceEvent event = new TraceEvent();
        event.setId(id);
        event.setEventKey(key);
        event.setTenantId("maison-a");
        event.setTraceId("trace-" + id);
        event.setReferenceId(reference);
        event.setSource("commerce-runtime");
        event.setStage("Order");
        event.setStageKey("order");
        event.setStatus(status);
        event.setMessage("message-" + id);
        event.setDetailsJson(detailsJson);
        event.setOccurredAt(java.time.LocalDateTime.now().plusSeconds(id));
        return event;
    }
}
