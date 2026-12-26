package com.deepcommerce.adminbff.infrastructure.client;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.payment.url:http://payment-service:8082}")
    private String paymentServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.clone().baseUrl(paymentServiceUrl).build();
    }

    // PaymentController returns platform Result(data, traceId), not the order-service envelope.
    private static final ObjectReader RESPONSE = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .readerFor(new TypeReference<Map<String, Object>>() {});

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment response could not be verified. Reconcile before retrying a command.");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(WebClient.RequestHeadersSpec<?> request) {
        try {
            byte[] bytes = request.retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), response -> response.createException())
                    .bodyToMono(byte[].class).block();
            if (bytes == null) throw unavailable();
            Map<String, Object> result = RESPONSE.readValue(bytes);
            if (result == null || result.containsKey("code") || !(result.get("data") instanceof Map<?, ?> value)) {
                throw unavailable();
            }
            return (Map<String, Object>) value;
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                throw new ResponseStatusException(ex.getStatusCode(), "Payment request rejected");
            }
            throw unavailable();
        } catch (WebClientException | IOException ex) {
            throw unavailable();
        }
    }

    private static long integer(Object raw) {
        if (raw instanceof Integer || raw instanceof Long) return ((Number) raw).longValue();
        throw unavailable();
    }

    private static String text(Object raw) {
        if (raw instanceof String s && !s.isBlank()) return s;
        throw unavailable();
    }

    private static BigDecimal decimal(Object raw) {
        if (raw instanceof BigDecimal value) return value;
        if (raw instanceof Long || raw instanceof Integer || raw instanceof java.math.BigInteger) {
            return new BigDecimal(raw.toString());
        }
        if (raw instanceof String value) {
            try {
                return new BigDecimal(value);
            } catch (NumberFormatException ignored) {
                throw unavailable();
            }
        }
        throw unavailable();
    }

    private static void verifyPayment(Object row) {
        if (!(row instanceof Map<?, ?> item) || integer(item.get("id")) <= 0) throw unavailable();
        text(item.get("paymentNo"));
        text(item.get("currency"));
        text(item.get("status"));
        decimal(item.get("amount"));
    }

    public Map<String, Object> listPayments(int page, int size, String status) {
        if (page < 0 || size < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        var result = data(getClient().get().uri(builder -> {
            builder.path("/api/v1/payments").queryParam("page", page).queryParam("size", size);
            if (status != null && !status.isEmpty()) {
                return builder.queryParam("status", "{status}").build(status);
            }
            return builder.build();
        }));
        long total = integer(result.get("totalElements"));
        if (integer(result.get("number")) != page || integer(result.get("size")) != size
                || !(result.get("last") instanceof Boolean last) || total < 0
                || !(result.get("content") instanceof List<?> content) || content.size() > size
                || content.size() != Math.min(size, Math.max(0L, total - (long) page * size))
                || last != (((long) page + 1) * size >= total)) {
            throw unavailable();
        }
        content.forEach(PaymentServiceClient::verifyPayment);
        return Map.of("data", result);
    }

    private Map<String, Object> payment(Long id) {
        if (id == null || id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment id");
        var item = data(getClient().get().uri("/api/v1/payments/{id}", id));
        verifyPayment(item);
        if (integer(item.get("id")) != id) throw unavailable();
        return item;
    }

    public Map<String, Object> getPayment(Long id) {
        return Map.of("data", payment(id));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createPayment(Map<String, Object> request) {
        try {
            return getClient().post()
                    .uri("/api/v1/payments")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service createPayment: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> initiatePayment(Long id, String provider) {
        try {
            return getClient().post()
                    .uri("/api/v1/payments/{provider}/initiate", provider)
                    .bodyValue(Map.of("paymentId", id))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service initiatePayment: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> closePayment(Long id) {
        try {
            return getClient().post()
                    .uri("/api/v1/payments/{id}/close", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service closePayment: {}", e.getMessage());
            return null;
        }
    }

    // A Refund id is not a Payment id. Only project a payment after verifying both receipts.
    public Map<String, Object> refundPayment(Long id, BigDecimal amount, String reason, String key) {
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing refund command key");
        }
        if (amount == null || amount.signum() <= 0 || reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid refund request");
        }
        var original = payment(id);
        String previous = text(original.get("status"));
        if (!"SUCCESS".equals(previous) && !"PARTIAL_REFUNDED".equals(previous)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not refundable");
        }
        BigDecimal paid = decimal(original.get("amount"));
        if (amount.compareTo(paid) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refund exceeds payment");
        }
        return submitRefund(id, amount, reason, original, key);
    }

    // A return must match the local order and the entire original payment before submitting.
    public void refundForReturn(Long id, String paymentNo, String orderNo, BigDecimal amount,
                                String currency, String reason, Long sagaId) {
        if (sagaId == null || sagaId <= 0 || id == null || id <= 0 || paymentNo == null || paymentNo.isBlank()
                || orderNo == null || orderNo.isBlank() || currency == null || currency.isBlank()
                || amount == null || amount.signum() <= 0 || reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Incomplete return payment");
        }
        var original = payment(id);
        if (!paymentNo.equals(original.get("paymentNo")) || !orderNo.equals(original.get("orderNo"))
                || !currency.equals(original.get("currency"))
                || !List.of("SUCCESS", "REFUNDED").contains(original.get("status"))
                || amount.compareTo(decimal(original.get("amount"))) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Return payment mismatch");
        }
        // A local rollback must replay the same command, even if the remote payment is now fully refunded.
        String key = "return:" + sagaId + ":" + paymentNo;
        submitRefund(id, amount, reason, original, key);
    }

    private Map<String, Object> submitRefund(Long id, BigDecimal amount, String reason,
                                             Map<String, Object> original, String key) {
        String previous = text(original.get("status"));
        BigDecimal paid = decimal(original.get("amount"));
        var refund = data(getClient().post().uri("/api/v1/payments/{id}/refund", id)
                .header("Idempotency-Key", key)
                .bodyValue(Map.of("amount", amount, "reason", reason)));
        if (integer(refund.get("id")) <= 0 || integer(refund.get("paymentId")) != id
                || !original.get("currency").equals(refund.get("currency"))
                || amount.compareTo(decimal(refund.get("amount"))) != 0) {
            throw unavailable();
        }
        text(refund.get("refundNo"));
        if (!"SUCCESS".equals(text(refund.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Refund not confirmed. Reconcile before retrying.");
        }
        var current = payment(id);
        if (!original.get("paymentNo").equals(current.get("paymentNo"))
                || !java.util.Objects.equals(original.get("orderNo"), current.get("orderNo"))
                || !original.get("currency").equals(current.get("currency"))
                || paid.compareTo(decimal(current.get("amount"))) != 0
                || !List.of("REFUNDED", "PARTIAL_REFUNDED").contains(current.get("status"))
                || ("REFUNDED".equals(previous) && !"REFUNDED".equals(current.get("status")))
                || ("SUCCESS".equals(previous)
                    && (amount.compareTo(paid) == 0) != "REFUNDED".equals(current.get("status")))) {
            throw unavailable();
        }
        return Map.of("data", current, "previousStatus", previous);
    }
}
