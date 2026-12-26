package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.adminbff.adapter.web.AdminController;
import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.metrics.BusinessMetrics;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceClientTest {
    private static final String PAYMENT = """
            {"id":31,"orderNo":"ORD-31","paymentNo":"PAY-31","amount":9007199254740991.99,
            "currency":"EUR","status":"SUCCESS","paymentMethod":"card","channel":"WEB"}
            """;
    private static final String PAGE = """
            {"content":[%s],"number":0,"size":1,"last":false,"totalElements":4294967297}
            """.formatted(PAYMENT);
    private static final String REFUND = """
            {"id":901,"paymentId":31,"refundNo":"REF-901","amount":9007199254740991.99,
            "currency":"EUR","status":"SUCCESS"}
            """;
    private static final Map<String, String> REQUEST = Map.of("amount", "9007199254740991.99", "reason", "return");

    @Mock AuditService audit;
    @Mock BusinessMetrics metrics;
    @Spy PaymentServiceClient client = new PaymentServiceClient(WebClient.builder());
    @InjectMocks AdminController controller;

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile String payment = PAYMENT;
    private volatile String after = PAYMENT.replace("SUCCESS", "REFUNDED");
    private volatile String page = PAGE;
    private volatile String refund = REFUND;
    private final List<String> refundKeys = new CopyOnWriteArrayList<>();
    private volatile String request;
    private volatile int status = 200;

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().toString();
                calls.add(exchange.getRequestMethod() + " " + path);
                String body;
                if ("POST".equals(exchange.getRequestMethod())) {
                    refundKeys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                    request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    body = refund;
                } else if (path.contains("?")) {
                    body = page;
                } else {
                    body = request == null ? payment : after;
                }
                byte[] bytes = (status >= 400 ? "private upstream detail" :
                        "{\"data\":" + body + ",\"traceId\":\"trace\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        ReflectionTestUtils.setField(client, "paymentServiceUrl", "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void rejected(int code, Runnable action) {
        var error = assertThrows(ResponseStatusException.class, action::run);
        assertThat(error.getStatusCode().value()).isEqualTo(code);
        assertThat(error.getMessage()).doesNotContain("private upstream detail");
        verifyNoInteractions(audit, metrics);
    }

    @Test
    void unavailableLedgerAndUnquotedCreationNeverReturnFabricatedSuccess() {
        rejected(501, () -> controller.listPaymentTransactions());
        rejected(410, () -> controller.createPayment(Map.of("orderNo", "ORD-31")));
        assertThat(calls).isEmpty();
    }

    @Test
    void actualPaymentAndPagePreserveIdentifiersAmountsAndLongTotals() {
        var detail = controller.getPayment(31L).getData();
        assertThat(detail.id()).isEqualTo(31L);
        assertThat(detail.orderNo()).isEqualTo("ORD-31");
        assertThat(detail.amount()).isEqualByComparingTo("9007199254740991.99");
        assertThat(detail.currency()).isEqualTo("EUR");
        var result = controller.listPayments(0, 1, "SUCCESS").getData();
        assertThat(result.getTotal()).isEqualTo(4294967297L);
        assertThat(result.getHasNext()).isTrue();
        assertThat(result.getData()).containsExactly(detail);
        assertThat(calls).containsExactly("GET /api/v1/payments/31",
                "GET /api/v1/payments?page=0&size=1&status=SUCCESS");
    }

    @Test
    void onlyAnActualEmptyPageIsEmpty() {
        page = "{\"content\":[],\"number\":0,\"size\":10,\"last\":true,\"totalElements\":0}";
        assertThat(controller.listPayments(0, 10, null).getData().getData()).isEmpty();
        assertThat(calls).containsExactly("GET /api/v1/payments?page=0&size=10");
    }

    @ParameterizedTest
    @CsvSource({"302,503", "403,403", "404,404", "409,409", "502,503"})
    void backendErrorsDoNotBecomeEmptyPagesOrFalseNotFound(int upstream, int expected) {
        status = upstream;
        rejected(expected, () -> controller.listPayments(0, 1, null));
        rejected(expected, () -> controller.getPayment(31L));
        assertThat(calls).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "[]", "broken", "31=>32", "EUR=> ", "PAY-31=> ",
            "9007199254740991.99=>null", "9007199254740991.99=>true", "SUCCESS=> "})
    void noDefaultCurrencyOrAmountAndNoCrossPaymentRead(String input) {
        String[] parts = input.split("=>", 2);
        payment = parts.length == 2 ? PAYMENT.replace(parts[0], parts[1]) : input;
        rejected(503, () -> controller.getPayment(31L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"content\":[]}", "content=>other", "EUR=> ",
            "4294967297=>-1", "false=>null", "\"number\":0=>\"number\":1"})
    void incompletePageIsRejectedAsAWhole(String input) {
        String[] parts = input.split("=>", 2);
        page = parts.length == 2 ? PAGE.replace(parts[0], parts[1]) : input;
        rejected(503, () -> controller.listPayments(0, 1, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "invalid", "-1", "0", "9007199254740992.00"})
    void rejectInvalidOrExcessiveAmountsBeforeCommand(String amount) {
        rejected(400, () -> controller.refundPayment(31L, "key-31", Map.of("amount", amount, "reason", "return")));
        rejected(400, () -> controller.refundPayment(31L, "key-31", Map.of("reason", "return")));
        assertThat(request).isNull();
    }

    @Test
    void successfulRefundReturnsPaymentReadbackNotRefundIdentifier() {
        var result = controller.refundPayment(31L, "key-31", REQUEST).getData();
        assertThat(result.id()).isEqualTo(31L);
        assertThat(result.paymentNo()).isEqualTo("PAY-31");
        assertThat(result.status()).isEqualTo("REFUNDED");
        assertThat(result.amount()).isEqualByComparingTo(REQUEST.get("amount"));
        assertThat(request).contains("\"amount\":9007199254740991.99", "\"reason\":\"return\"");
        assertThat(calls).containsExactly("GET /api/v1/payments/31", "POST /api/v1/payments/31/refund",
                "GET /api/v1/payments/31");
        verify(audit).recordAction("PAYMENT", "31", "REFUND", "system", "SUCCESS", "SUCCESS", "REFUNDED");
        verifyNoMoreInteractions(audit);
    }

    @Test
    void partialRefundUsesActualPaymentState() {
        refund = REFUND.replace("9007199254740991.99", "0.01");
        after = after.replace("REFUNDED", "PARTIAL_REFUNDED");
        var result = controller.refundPayment(31L, "key-31", Map.of("amount", "0.01", "reason", "return")).getData();
        assertThat(result.status()).isEqualTo("PARTIAL_REFUNDED");
        verify(audit).recordAction("PAYMENT", "31", "REFUND", "system", "SUCCESS", "SUCCESS", "PARTIAL_REFUNDED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "FAILED"})
    void unconfirmedRefundIsNotSettlement(String state) {
        refund = REFUND.replace("SUCCESS", state);
        rejected(409, () -> controller.refundPayment(31L, "key-31", REQUEST));
        assertThat(calls).containsExactly("GET /api/v1/payments/31", "POST /api/v1/payments/31/refund");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "901=>null", "REF-901=> ", "31=>33", "EUR=>USD", "9007199254740991.99=>0.01"})
    void malformedOrUnrelatedRefundCannotSucceed(String input) {
        String[] parts = input.split("=>", 2);
        refund = parts.length == 1 ? input : REFUND.replace(parts[0], parts[1]);
        rejected(503, () -> controller.refundPayment(31L, "key-31", REQUEST));
        assertThat(calls).containsExactly("GET /api/v1/payments/31", "POST /api/v1/payments/31/refund");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PAY-31", "ORD-31", "EUR", "REFUNDED", "9007199254740991.99"})
    void changedOriginalOrMissingFinalStateRequiresReconciliation(String field) {
        after = after.replace(field, field.equals("9007199254740991.99") ? "1" : "different");
        rejected(503, () -> controller.refundPayment(31L, "key-31", REQUEST));
        assertThat(calls).hasSize(3);
    }

    @Test
    void alreadyRefundedPaymentIsNotSubmittedAgain() {
        payment = after;
        rejected(409, () -> controller.refundPayment(31L, "key-31", REQUEST));
        assertThat(calls).containsExactly("GET /api/v1/payments/31");
    }

    @Test
    void remainingRefundUsesPreviousPartialState() {
        payment = PAYMENT.replace("SUCCESS", "PARTIAL_REFUNDED");
        refund = REFUND.replace("9007199254740991.99", "1.00");
        var result = controller.refundPayment(31L, "key-31", Map.of("amount", "1.00", "reason", "return")).getData();
        assertThat(result.status()).isEqualTo("REFUNDED");
        verify(audit).recordAction("PAYMENT", "31", "REFUND", "system", "SUCCESS", "PARTIAL_REFUNDED", "REFUNDED");
    }

    @Test
    void firstPartialRefundCannotBeAuditedAsFullSettlement() {
        refund = REFUND.replace("9007199254740991.99", "0.01");
        rejected(503, () -> controller.refundPayment(31L, "key-31", Map.of("amount", "0.01", "reason", "return")));
        assertThat(calls).hasSize(3);
    }

    @Test
    void missingRowsInNonEmptyPageDoNotLookLikeAnEmptyResult() {
        page = PAGE.replace(PAYMENT, "");
        rejected(503, () -> controller.listPayments(0, 1, null));
    }

    private void returnPayment() {
        client.refundForReturn(31L, "PAY-31", "ORD-31", new java.math.BigDecimal(REQUEST.get("amount")),
                "EUR", "return", 7L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORD-31", "PAY-31", "EUR", "SUCCESS", "9007199254740991.99"})
    void staleReturnBindingStopsBeforePayout(String changed) {
        payment = PAYMENT.replace(changed, changed.startsWith("9") ? "9007199254740991.98" : "other");
        rejected(409, this::returnPayment);
        assertThat(calls).containsExactly("GET /api/v1/payments/31");
    }

    @Test
    void partialSettlementCannotCompleteReturn() {
        after = PAYMENT.replace("SUCCESS", "PARTIAL_REFUNDED");
        rejected(503, this::returnPayment);
        assertThat(calls).containsExactly("GET /api/v1/payments/31", "POST /api/v1/payments/31/refund",
                "GET /api/v1/payments/31");
    }

    @Test
    void returnWaitsForMatchingPaymentReadback() {
        returnPayment();
        assertThat(calls).containsExactly("GET /api/v1/payments/31", "POST /api/v1/payments/31/refund",
                "GET /api/v1/payments/31");
    }

    @Test
    void missingCommandKeyStopsBeforeCallingPayment() {
        rejected(400, () -> controller.refundPayment(31L, " ", REQUEST));
        assertThat(calls).isEmpty();
    }

    @Test
    void partialRetryPreservesCallerKeyButIndependentRefundDoesNotReuseIt() {
        var body = Map.of("amount", "30", "reason", "return");
        refund = REFUND.replace("9007199254740991.99", "30.00");
        after = PAYMENT.replace("SUCCESS", "PARTIAL_REFUNDED");
        for (var key : List.of("first", "first", "second")) {
            assertThat(controller.refundPayment(31L, key, body).getData().status()).isEqualTo("PARTIAL_REFUNDED");
        }
        assertThat(refundKeys).containsExactly("first", "first", "second");
    }

    @Test
    void fullRefundReadbackAfterLocalRollbackRequiresSameSagaReceipt() {
        returnPayment();
        payment = after;
        returnPayment();
        assertThat(refundKeys).containsExactly("return:7:PAY-31", "return:7:PAY-31");
        refund = REFUND.replace("SUCCESS", "PENDING");
        rejected(409, this::returnPayment);
    }
}
