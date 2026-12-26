package com.deepcommerce.payment;

import com.deepcommerce.payment.application.channel.*;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RefundChannelBindingTest {
    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final PaymentRepository payments = mock(PaymentRepository.class);

    private PaymentChannel channel(String vendor) {
        var mapper = new ObjectMapper();
        PaymentChannel result = switch (vendor) {
            case "wechat" -> new WechatPayChannel(payments, mapper, http);
            case "alipay" -> new AlipayChannel(payments, mapper, http);
            case "union" -> new UnionPayChannel(payments, mapper, http);
            default -> throw new AssertionError(vendor);
        };
        ReflectionTestUtils.setField(result, "mockUrl", "http://channel");
        return result;
    }

    private Payment paid() {
        var payment = new Payment();
        payment.setPaymentNo("PAY-31");
        payment.setThirdPartyTxId("tx-31");
        payment.setId(31L);
        payment.setAmount(new BigDecimal("100"));
        payment.setCurrency("CNY");
        return payment;
    }

    @ParameterizedTest
    @CsvSource({
            "alipay, $.biz_content.out_request_no, $.biz_content.out_trade_no, PAY-31",
            "wechat, $.out_refund_no, $.out_trade_no, PAY-31",
            "union, $.orderId, $.origQryId, tx-31"
    })
    void requestAndReceiptUseTheReservedNumber(String vendor, String key, String original, String value) {
        var body = switch (vendor) {
            case "alipay" -> """
                    {"alipay_trade_refund_response":{"code":"10000","trade_no":"tx-31"}}
                    """;
            case "wechat" -> """
                    {"status":"SUCCESS","out_refund_no":"R31","refund_id":"provider-1"}
                    """;
            case "union" -> """
                    {"respCode":"00","orderId":"R31","queryId":"provider-2"}
                    """;
            default -> throw new AssertionError(vendor);
        };
        server.expect(jsonPath(key).value("R31")).andExpect(jsonPath(original).value(value))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        var response = channel(vendor).refund(paid(), BigDecimal.TEN, "return", "R31");
        server.verify();
        assertThat(response.getRefundNo()).isEqualTo("R31");
        assertThat(response.getStatus()).isEqualTo("SUCCESS");
    }

    @ParameterizedTest
    @CsvSource({
            "wechat, '{\"status\":\"SUCCESS\",\"out_refund_no\":\"other\"}'",
            "union, '{\"respCode\":\"00\",\"orderId\":\"other\"}'",
            "union, '{\"respCode\":\"03\",\"orderId\":\"R31\"}'"
    })
    void ambiguousResponseDoesNotConfirmPayment(String vendor, String json) {
        server.expect(anything()).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        assertThat(channel(vendor).refund(paid(), BigDecimal.TEN, "return", "R31")).isNull();
        server.verify();
    }
}
