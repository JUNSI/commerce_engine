package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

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

    @SuppressWarnings("unchecked")
    public Map<String, Object> listPayments(int page, int size, String status) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder.path("/api/v1/payments")
                                .queryParam("page", page)
                                .queryParam("size", size);
                        if (status != null && !status.isEmpty()) {
                            builder.queryParam("status", status);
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
}
