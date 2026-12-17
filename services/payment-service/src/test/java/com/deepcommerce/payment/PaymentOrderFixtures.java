package com.deepcommerce.payment;

import com.deepcommerce.payment.application.service.PaymentOrderAccess;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Action;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Confirmation;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Order;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Failure;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Rejection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Only the external order authority and verified PSP evidence boundary are simulated. */
@TestConfiguration(proxyBeanMethods = false)
class PaymentOrderFixtures {
    private static final String CUSTOMER = UUID.randomUUID().toString();
    static final String OTHER = UUID.randomUUID().toString();
    private static final Instant EXPIRES = Instant.now().plusSeconds(3600);

    static HttpHeaders headers(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(CUSTOMER);
        headers.set("X-CE-Tenant-Id", "Tenant-A");
        headers.set("X-Channel", "WEB");
        headers.set("Idempotency-Key", key);
        return headers;
    }

    @Bean
    PaymentOrderAccess access() {
        return (credential, tenant, channel, action, target) -> {
            boolean other = credential.equals("Bearer " + OTHER);
            if (!other && !credential.equals("Bearer " + CUSTOMER)) throw new Rejection(Failure.UNAUTHENTICATED);
            if (!tenant.equals("Tenant-A") || !channel.equals("WEB")) throw new Rejection(Failure.DENIED);
            String number = switch (action) {
                case READ -> "ORD001";
                case CANCEL -> "ORD002";
                default -> target;
            };
            Long id = Map.of("ORD001", 41L, "ORD002", 82L, "UNKNOWN-PSP", 83L, "WRONG-PSP", 84L,
                    "ROLLBACK", 85L, "EXPIRED", 86L).get(number);
            if (id == null) throw new Rejection(Failure.DENIED);
            boolean card = id == 82 || id == 83 || id == 84;
            if (action == Action.PREAUTHORIZE && !card) throw new Rejection(Failure.DENIED);
            return new Order("test-issuer", other ? "Bob" : "Alice", tenant, "Maison-A", "CN", "Seller-A",
                    channel, id, number, "quote-" + id, id == 85 ? "release-retry" : "release-A",
                    "merchant-A", card ? "CREDIT_CARD" : "ALIPAY",
                    new BigDecimal(card ? "200.00" : "100.00"), "CNY", id == 86 ? Instant.EPOCH : EXPIRES);
        };
    }

    @Bean
    PaymentOrderAccess.ChannelEvidence evidence() {
        return (action, order, key, original) -> {
            if ("UNKNOWN-PSP".equals(order.orderNo())) return null;
            if (action == Action.CANCEL && (original == null || !original.startsWith("auth-"))) return null;
            String merchant = "WRONG-PSP".equals(order.orderNo()) ? "merchant-B" : order.merchantId();
            return new Confirmation(action, key, merchant, order.orderNo(), order.currency(), order.amount(),
                    (action == Action.CANCEL ? "cancel-" : "auth-") + key, original);
        };
    }
}
