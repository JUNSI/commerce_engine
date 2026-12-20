package com.deepcommerce.payment;

import com.deepcommerce.payment.application.service.PaymentOrderAccess;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Action;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Confirmation;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Order;
import com.deepcommerce.payment.application.service.PaymentOrderCommands;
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
        var snapshots = Map.of("ORD002", captured("ORD002", 82), "WRONG-PSP", captured("WRONG-PSP", 84));
        var authorizations = new java.util.concurrent.ConcurrentHashMap<String, String>();
        return (action, number, key, original) -> {
            Order order = snapshots.get(number);
            if (order == null) return null;
            String reference = (action == Action.CANCEL ? "cancel-" : "auth-") + key;
            if (action == Action.PREAUTHORIZE) authorizations.putIfAbsent(reference, number);
            if (action == Action.CANCEL && (original == null || !number.equals(authorizations.get(original)))) return null;
            String merchant = "WRONG-PSP".equals(number) ? "merchant-B" : order.merchantId();
            return new Confirmation(action, key, merchant, number, order.currency(), order.amount(),
                    reference, original, PaymentOrderCommands.confirmationSnapshotId(order));
        };
    }

    private Order captured(String number, long id) {
        return new Order("test-issuer", "Alice", "Tenant-A", "Maison-A", "CN", "Seller-A", "WEB",
                id, number, "quote-" + id, "release-A", "merchant-A", "CREDIT_CARD",
                new BigDecimal("200.00"), "CNY", EXPIRES);
    }
}
