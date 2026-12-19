package com.deepcommerce.order;

import com.deepcommerce.order.application.service.StandaloneOrderAuthority;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@TestConfiguration(proxyBeanMethods = false)
class StandaloneGrants {
    private static final String A = UUID.randomUUID().toString();
    private static final String SECOND = UUID.randomUUID().toString();
    private static final String B = UUID.randomUUID().toString();
    private static final String OTHER = UUID.randomUUID().toString();
    private static final String ROLLBACK = UUID.randomUUID().toString();
    private static final String MARKET = UUID.randomUUID().toString();

    static void authenticate(HttpHeaders headers, int amount) {
        headers.setBearerAuth(amount == 100 ? A : SECOND);
        headers.set("X-CE-Tenant-Id", "Tenant-A");
    }

    static HttpHeaders rollbackBuyer() { return headers(ROLLBACK, "Tenant-A"); }
    static HttpHeaders otherTenant() { return headers(B, "tenant-a"); }
    static HttpHeaders otherBuyer() { return headers(OTHER, "Tenant-A"); }
    static HttpHeaders otherMarket() { return headers(MARKET, "Tenant-A"); }
    static HttpHeaders wrongSelection() { return headers(A, "tenant-a"); }

    private static HttpHeaders headers(String token, String tenant) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.set("X-CE-Tenant-Id", tenant);
        return headers;
    }

    @Bean
    StandaloneOrderAuthority authority() {
        return new StandaloneOrderAuthority() {
            private final Map<String, Buyer> grants = Map.of(
                    "Bearer " + A, buyer("alice", "Tenant-A", "CN"),
                    "Bearer " + SECOND, buyer("bob", "Tenant-A", "CN"),
                    "Bearer " + B, buyer("alice", "tenant-a", "CN"),
                    "Bearer " + OTHER, buyer("Alice", "Tenant-A", "CN"),
                    "Bearer " + ROLLBACK, buyer("rollback", "Tenant-A", "CN"),
                    "Bearer " + MARKET, buyer("alice", "Tenant-A", "cn"));

            private Buyer buyer(String subject, String tenant, String market) {
                return new Buyer("test-issuer", subject, 1, tenant, "Maison", market, "Seller");
            }

            @Override
            public Buyer verify(String authorization, String tenant, Operation operation) {
                var buyer = grants.get(authorization);
                if (buyer == null) throw new DcException(DcErrorCode.UNAUTHORIZED);
                if (operation == Operation.CREATE && !buyer.equals(grants.get("Bearer " + A))
                        && !buyer.equals(grants.get("Bearer " + ROLLBACK))
                        && !buyer.equals(grants.get("Bearer " + SECOND))) {
                    throw new DcException(DcErrorCode.FORBIDDEN);
                }
                return buyer;
            }

            @Override
            public Draft authorizeDraft(Buyer buyer, String channel, Map<String, Object> intent) {
                var amount = new BigDecimal("bob".equals(buyer.subject()) ? "200.00" : "100.00");
                if (!"WEB".equals(channel) || !Integer.valueOf(1).equals(intent.get("customerId"))
                        || !"CNY".equals(intent.get("currency")) || !List.of().equals(intent.get("items"))
                        || intent.size() != 4 || amount.compareTo(new BigDecimal(intent.get("amount").toString())) != 0) {
                    throw new DcException(DcErrorCode.FORBIDDEN);
                }
                var release = "rollback".equals(buyer.subject()) ? "test-blocked" : "test-release-v1";
                return new Draft(amount, "CNY", List.of(), "test-quote-" + release + "-" + amount, release);
            }
        };
    }
}
