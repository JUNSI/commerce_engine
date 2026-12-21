package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.SagaService;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import com.deepcommerce.adminbff.infrastructure.metrics.BusinessMetrics;
import com.deepcommerce.adminbff.infrastructure.web.ResponseStatusExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class LegacySettlementTest {
    @Mock private SagaService sagas;
    @Mock private OrderServiceClient orders;
    @Mock private PaymentServiceClient payments;
    @Mock private BusinessMetrics metrics;
    @Mock private AuditService audit;
    @InjectMocks private AdminController controller;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ResponseStatusExceptionHandler()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"result\":\"FAILED\"}",
            "{\"result\":\"SUCCESS\",\"thirdPartyTxId\":\"forged\"}"})
    void evenRepeatedAdminRequestsCannotSettleAnOrder(String body) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            reject("/payments/31/callback", body, 410);
            reject("/sagas/payment-callback/ORD-31", body, 410);
            reject("/orders/31/pay", body, 409);
        }
        verifyNoInteractions(sagas, orders, payments, metrics, audit);
    }

    private void reject(String path, String body, int code) throws Exception {
        mvc.perform(post("/admin/api/v1" + path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(code))
                .andExpect(jsonPath("$.code").value(String.valueOf(code)));
    }
}
