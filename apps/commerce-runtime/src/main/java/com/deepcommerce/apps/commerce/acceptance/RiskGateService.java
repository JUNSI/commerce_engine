package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Risk gate for order acceptance. Fail-closed by default: an unconfigured provider,
 * timeout, non-2xx response or malformed response is reported as RPC_ERROR and is never
 * treated as PASS. A controlled simulator is available only behind an explicit non-production
 * flag and is labelled with {@code simulated=true} and a test-provider name.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RiskGateService {

    public static final String PASS = "PASS";
    public static final String REVIEW = "REVIEW";
    public static final String REJECT = "REJECT";
    public static final String RPC_ERROR = "RPC_ERROR";

    private static final Set<String> DECISIONS = Set.of(PASS, REVIEW, REJECT);

    public record Assessment(String decision, String provider, String reason, boolean simulated) {}

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.risk.url:}")
    private String riskUrl;

    @Value("${ce.risk.simulator-allowed:false}")
    private boolean simulatorAllowed;

    @Value("${ce.risk.simulated-decision:PASS}")
    private String simulatedDecision;

    @Value("${ce.risk.timeout-ms:1500}")
    private long timeoutMs;

    @Value("${ce.risk.token:}")
    private String riskToken;

    public Assessment assess(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items) {
        if (riskUrl != null && !riskUrl.isBlank()) {
            return callRiskProvider(scope, order, quoteNo, items);
        }
        if (simulatorAllowed) {
            String decision = simulatedDecision == null ? PASS
                : simulatedDecision.trim().toUpperCase(Locale.ROOT);
            if (!DECISIONS.contains(decision)) {
                decision = RPC_ERROR;
            }
            return new Assessment(decision, "TEST_RISK_SIMULATOR",
                decision.equals(RPC_ERROR) ? "Invalid simulated risk decision" : "Controlled test simulator decision",
                true);
        }
        return new Assessment(RPC_ERROR, "RISK_UNCONFIGURED",
            "Risk provider is not configured and simulator is disabled", false);
    }

    private Assessment callRiskProvider(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tenantId", scope.getTenantId());
            payload.put("maisonId", scope.getMaisonId());
            payload.put("orderNo", order.getOrderNo());
            payload.put("quoteNo", quoteNo);
            payload.put("customerId", order.getCustomerId());
            payload.put("channel", order.getChannel());
            payload.put("storeCode", order.getStoreCode());
            payload.put("currency", order.getCurrency());
            payload.put("totalAmount", order.getTotalAmount());
            payload.put("items", items == null ? List.of() : items.stream().map(item -> {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("sku", item.getSkuId());
                line.put("quantity", item.getQty());
                line.put("unitPrice", item.getPriceSnapshot());
                line.put("lineTotal", item.getLineTotal());
                return line;
            }).toList());
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(riskUrl))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)));
            if (riskToken != null && !riskToken.isBlank()) {
                builder.header("Authorization", "Bearer " + riskToken);
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new Assessment(RPC_ERROR, "HTTP_RISK",
                    "Risk provider returned HTTP " + response.statusCode(), false);
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") && !root.get("data").isNull() ? root.get("data") : root;
            String decision = data.path("decision").asText("").trim().toUpperCase(Locale.ROOT);
            String reason = data.path("reason").asText(null);
            if (!DECISIONS.contains(decision)) {
                return new Assessment(RPC_ERROR, "HTTP_RISK",
                    "Risk provider returned unknown decision", false);
            }
            return new Assessment(decision, "HTTP_RISK", reason, false);
        } catch (Exception e) {
            log.warn("Risk provider call failed for order {}: {}", order.getOrderNo(), e.getMessage());
            return new Assessment(RPC_ERROR, "HTTP_RISK",
                "Risk provider unavailable: " + e.getClass().getSimpleName(), false);
        }
    }
}
