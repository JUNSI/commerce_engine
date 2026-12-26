package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.util.ArrayList;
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
        return webClientBuilder.baseUrl(paymentServiceUrl).build();
    }

    public Map<String, Object> listPayments(int page, int size, String status) {
        return listPayments(page, size, status, null);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listPayments(int page, int size, String status, String search) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder.path("/api/v1/payments")
                                .queryParam("page", page)
                                .queryParam("size", size);
                        if (status != null && !status.isEmpty()) {
                            builder.queryParam("status", status);
                        }
                        if (search != null && !search.isEmpty()) {
                            builder.queryParam("search", search);
                        }
                        return builder.build();
                    })
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service listPayments: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getPayment(Long id) {
        try {
            return getClient().get()
                    .uri("/api/v1/payments/{id}", id)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service getPayment: {}", e.getMessage());
            return null;
        }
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
    public Map<String, Object> markPaid(Long id, String thirdPartyTxId) {
        try {
            return getClient().post()
                    .uri("/api/v1/payments/{id}/pay", id)
                    .bodyValue(Map.of("thirdPartyTxId", thirdPartyTxId != null ? thirdPartyTxId : "TX" + System.currentTimeMillis()))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service markPaid: {}", e.getMessage());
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

    @SuppressWarnings("unchecked")
    public Map<String, Object> refundPayment(Long id, BigDecimal amount, String reason) {
        try {
            return getClient().post()
                    .uri("/api/v1/payments/{id}/refund", id)
                    .bodyValue(Map.of("amount", amount != null ? amount : BigDecimal.ZERO, "reason", reason != null ? reason : "Customer refund"))
                    .retrieve()
                    .bodyToMono(Map.class)
            .block();
        } catch (Exception e) {
            log.warn("Failed to call payment-service refundPayment: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listPaymentsByOrderNos(List<String> orderNos) {
        if (orderNos == null || orderNos.isEmpty()) {
            return List.of();
        }
        try {
            Map<String, Object> response = getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/payments/batch")
                        .queryParam("orderNos", String.join(",", orderNos.stream()
                            .filter(no -> no != null && !no.isBlank()).distinct().toList()))
                        .build())
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
            if (response == null || !(response.get("data") instanceof List<?> list)) {
                return List.of();
            }
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Failed to call payment runtime listPaymentsByOrderNos: {}", e.getMessage());
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listPaymentsByOrderNo(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            return List.of();
        }
        try {
            Map<String, Object> response = getClient().get()
                    .uri("/api/v1/payments/order/{orderNo}", orderNo)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
            if (response == null || !(response.get("data") instanceof List<?> list)) {
                return List.of();
            }
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Failed to call payment runtime listPaymentsByOrderNo: {}", e.getMessage());
            return List.of();
        }
    }
}
