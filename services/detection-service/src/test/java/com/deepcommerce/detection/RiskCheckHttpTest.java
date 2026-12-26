package com.deepcommerce.detection;

import com.deepcommerce.common.web.exception.GlobalExceptionHandler;
import com.deepcommerce.detection.adapter.web.RiskCheckController;
import com.deepcommerce.detection.application.service.RiskCheckService;
import com.deepcommerce.detection.domain.entity.RiskCheck;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RiskCheckHttpTest {
    private final RiskCheckService service = mock(RiskCheckService.class);
    private final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new RiskCheckController(service))
                    .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void evaluatesDecimalAmountAndReturnsTypedData() throws Exception {
        var risk = new RiskCheck();
        risk.setRiskScore(42);
        risk.setDecision("REVIEW");
        when(service.evaluate(anyMap())).thenAnswer(invocation -> {
            java.util.Map<String, Object> input = invocation.getArgument(0);
            assertThat(input.get("amount")).isEqualTo(new BigDecimal("100.20"));
            assertThat(input.get("currency")).isEqualTo("CNY");
            return risk;
        });
        mvc.perform(post("/api/v1/detection/evaluate").contentType("application/json").content("""
                {"orderId":"o","customerId":"c","channel":"WEB","amount":"100.20","currency":"CNY"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.riskScore").value(42))
                .andExpect(jsonPath("$.data.decision").value("REVIEW")).andExpect(jsonPath("$.traceId").exists());
    }

    @Test
    void legacyNumberHonorsExplicitCurrencyAndDefaultsOnlyWhenAbsent() throws Exception {
        var risk = new RiskCheck();
        risk.setDecision("PASS");
        when(service.evaluate(anyMap())).thenReturn(risk);
        for (String tail : java.util.List.of("", ",\"currency\":\"CNY\"", ",\"currency\":\"USD\"")) {
            mvc.perform(post("/api/v1/detection/evaluate").contentType("application/json")
                    .content("{\"orderId\":\"o\",\"customerId\":\"c\",\"channel\":\"WEB\",\"amount\":100.20" + tail + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.decision").value("PASS"));
        }
        verify(service, times(2)).evaluate(org.mockito.ArgumentMatchers.argThat(input ->
                "CNY".equals(input.get("currency")) && new BigDecimal("100.20").equals(input.get("amount"))));
        verify(service).evaluate(org.mockito.ArgumentMatchers.argThat(input ->
                "USD".equals(input.get("currency")) && new BigDecimal("100.20").equals(input.get("amount"))));
    }

    @Test
    void rejectsInvalidMoneyBeforeCallingRiskService() throws Exception {
        for (var payload : java.util.List.of(
                "{\"amount\":\"1.234\",\"currency\":\"CNY\"}",
                "{\"amount\":1.234,\"currency\":\"CNY\"}",
                "{\"amount\":1.20,\"currency\":null}",
                "{\"amount\":1.20,\"currency\":\"ZZZ\"}",
                "{\"amount\":1.20,\"currency\":\"\"}",
                "{\"amount\":\"1.20\",\"currency\":\"ZZZ\"}",
                "{\"amount\":\"1.00\"}",
                "{\"amount\":\"1.00\",\"currency\":\"cn\"}",
                "{\"currency\":\"CNY\"}")) {
            mvc.perform(post("/api/v1/detection/evaluate").contentType("application/json").content(payload))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
}
