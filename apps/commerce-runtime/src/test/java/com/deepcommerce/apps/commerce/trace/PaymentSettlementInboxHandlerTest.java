package com.deepcommerce.apps.commerce.trace;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentSettlementInboxHandlerTest {

    @Mock TraceService traceService;

    @Test
    void recordsScopedTraceFromPaymentSettlementCloudEvent() throws Exception {
        PaymentSettlementInboxHandler handler = new PaymentSettlementInboxHandler(traceService, new ObjectMapper());
        String payload = """
            {"paymentNo":"PAY-1","intentNo":"PINT-1","quoteNo":"QTE-1","orderNo":"ORD-1",
             "amount":128000.00,"currency":"CNY","merchantId":"MERCH-1","providerReference":"PSP-1",
             "policyReleaseId":"REL-1","policyVersion":"hash-1","tenantId":"maison-a"}
            """;
        CloudEvent event = CloudEventUtils.build(
            "payment-runtime", PaymentSettlementInboxHandler.EVENT_TYPE, "payment", "PAY-1",
            payload.getBytes(StandardCharsets.UTF_8), "1.0", 3L, "evt-1",
            "maison-a", "trace-abc", "corr-1", "web", "STORE-1", "biz-1");

        handler.handle(event);

        ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.forClass(Map.class);
        verify(traceService).record(eq("maison-a"), eq("ORD-1"), eq("payment-runtime"),
            eq("Payment"), eq("payment-settlement"), eq("success"), anyString(), details.capture());
        assertThat(details.getValue())
            .containsEntry("paymentNo", "PAY-1")
            .containsEntry("intentNo", "PINT-1")
            .containsEntry("quoteNo", "QTE-1")
            .containsEntry("orderNo", "ORD-1")
            .containsEntry("policyReleaseId", "REL-1")
            .containsEntry("eventId", "evt-1");
        // Handler must not leak invocation trace/tenant context to the listener thread.
        assertThat(TraceContext.getTraceId()).isEmpty();
        assertThat(TraceContext.getTenantId()).isEmpty();
    }

    @Test
    void rejectsMissingTenantAndDeclaresOnlySettlementEventType() {
        PaymentSettlementInboxHandler handler = new PaymentSettlementInboxHandler(traceService, new ObjectMapper());
        assertThat(handler.eventTypes()).containsExactly(PaymentSettlementInboxHandler.EVENT_TYPE);
        CloudEvent event = CloudEventUtils.build(
            "payment-runtime", PaymentSettlementInboxHandler.EVENT_TYPE, "payment", "PAY-2",
            "{}".getBytes(StandardCharsets.UTF_8), "1.0", null, "evt-2",
            "group", "trace-2", null, null, null, null);
        assertThatThrownBy(() -> handler.handle(event))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Group workspace");
        verifyNoInteractions(traceService);
    }
}
