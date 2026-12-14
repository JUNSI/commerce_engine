package com.deepcommerce.order;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.adapter.web.OrderController;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.common.web.config.SecurityHeadersFilter;
import com.deepcommerce.common.web.config.WebCommonConfig;
import com.deepcommerce.common.web.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

@WebMvcTest(OrderController.class)
@ContextConfiguration(classes = {OrderController.class, WebCommonConfig.class,
        SecurityHeadersFilter.class, GlobalExceptionHandler.class})
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder checkout;

    @MockBean
    private OrderService orderService;

    @Test
    void checkoutCannotListLegacyOrdersEvenWithClaimedStaffHeaders() throws Exception {
        when(checkout.enabled()).thenReturn(true);
        mockMvc.perform(get("/api/v1/orders")
                        .header("Authorization", "Bearer fixture")
                        .header("X-Channel", "ADMIN")
                        .param("customerId", "1")
                        .param("status", "DRAFT"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("DC-AUTH-002"))
                .andExpect(jsonPath("$.data").doesNotExist());
        verifyNoInteractions(orderService);
    }

    @Test
    void shouldGetOrder() throws Exception {
        Order order = new Order();
        order.setId(1L);
        when(orderService.getOrder(1L)).thenReturn(order);

        mockMvc.perform(get("/api/v1/orders/1")
                        .header("Idempotency-Key", "test-key")
                        .header("X-Channel", "WEB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(result -> assertEquals("test-key",
                        result.getRequest().getAttribute("idempotency.key")));
        verify(orderService).getOrder(1L);
    }

    @Test
    void shouldRetainSharedExceptionHandling() throws Exception {
        when(orderService.getOrder(1L)).thenThrow(new IllegalArgumentException("invalid order"));
        mockMvc.perform(get("/api/v1/orders/1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("invalid order"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1/confirm", "1/cancel", "1/risk-decision", "1/ecom-decision", "1/actions",
            "1/hold", "1/release-hold", "1/returns", "returns/1/audit", "returns/1/reset",
            "1/replacement", "1/staged-edit", "1/reship", "1/replacement/eligible"})
    void cutoverCannotAccessLegacyActions(String path) throws Exception {
        when(checkout.enabled()).thenReturn(true);
        String url = "/api/v1/orders/" + path;
        var request = path.endsWith("/eligible") ? get(url) : post(url).contentType("application/json").content("{}");
        mockMvc.perform(request.header("Authorization", "Bearer fixture").header("X-Channel", "ADMIN")
                        .header("Idempotency-Key", "test-key"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("DC-AUTH-002"));
        verifyNoInteractions(orderService);
    }

    @Test
    void originalConfirmationStillDelegatesWhenDisabled() throws Exception {
        mockMvc.perform(post("/api/v1/orders/1/confirm").header("X-Channel", "WEB")
                        .header("Idempotency-Key", "test-key")).andExpect(status().isOk());
        verify(orderService).confirmOrder(1L);
    }
}
