package com.deepcommerce.apps.commerce.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceServiceTest {

    @Mock TraceEventRepository repository;

    @Test
    void redactsSecretsPersonalDataAndCardNumbersBeforePersistence() throws Exception {
        when(repository.save(any(TraceEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        TraceService service = new TraceService(repository, new ObjectMapper());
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
        String json = captor.getValue().getDetailsJson();
        assertThat(json).contains("ORD-1", "REL-1", "safe-value");
        assertThat(json).doesNotContain("super-secret-token", "alice@example.com", "13800138000",
            "4111111111111111", "p@ss");
        assertThat(json).contains("[REDACTED]");
    }
}
