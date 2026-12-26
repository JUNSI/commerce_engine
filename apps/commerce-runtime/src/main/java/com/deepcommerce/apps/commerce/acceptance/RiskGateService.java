package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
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

    @Value("${ce.spokes.antifraud.mode:simulated}")
    private String antifraudMode;

    @Value("${ce.spokes.antifraud.endpoint:}")
    private String antifraudEndpoint;

    @Value("${ce.spokes.antifraud.credential-ref:}")
    private String antifraudCredentialRef;

    @Value("${ce.order.antifraud.via-integration.enabled:false}")
    private boolean antifraudViaIntegrationEnabled;

    @Autowired(required = false)
    private Environment environment;

    @Autowired(required = false)
    private CommerceIntegrationClient integrationClient;

    public Assessment assess(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items) {
        if (antifraudMode != null && "live".equalsIgnoreCase(antifraudMode.trim())) {
            return assessLive(scope, order, quoteNo, items);
        }
        if (riskUrl != null && !riskUrl.isBlank()) {
            return callRiskProvider(scope, order, quoteNo, items, riskUrl, riskToken);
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

    /**
     * R1.5 anti-fraud live mode: fail closed when the spoke endpoint or credential
     * reference is missing; never fall back to the simulator. When configured, the
     * real provider is called and any failure stays RPC_ERROR (never PASS).
     */
    private Assessment assessLive(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items) {
        if (antifraudEndpoint == null || antifraudEndpoint.isBlank()
            || antifraudCredentialRef == null || antifraudCredentialRef.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Anti-fraud live mode is not configured: ce.spokes.antifraud.endpoint and "
                    + "ce.spokes.antifraud.credential-ref are required (fail-closed)");
        }
        if (antifraudViaIntegrationEnabled) {
            if (integrationClient == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Anti-fraud via integration runtime is enabled but integration client is unavailable");
            }
            return callRiskProviderViaIntegration(scope, order, quoteNo, items);
        }
        String token = resolveCredential(antifraudCredentialRef.trim());
        if (token == null || token.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Anti-fraud credential reference could not be resolved: " + antifraudCredentialRef.trim()
                    + " (fail-closed)");
        }
        return callRiskProvider(scope, order, quoteNo, items, antifraudEndpoint.trim(), token);
    }

    private Assessment callRiskProviderViaIntegration(TransactionScope scope, Order order, String quoteNo,
                                                      List<OrderItem> items) {
        try {
            Map<String, Object> response = integrationClient.antifraudEvaluate(scope,
                riskPayload(scope, order, quoteNo, items), "risk:" + order.getOrderNo());
            return mapRiskResponse(response, "INTEGRATION_SPOKE:antifraud", false);
        } catch (RuntimeException e) {
            log.warn("Anti-fraud integration call failed for order {}: {}", order.getOrderNo(), e.getMessage());
            return new Assessment(RPC_ERROR, "INTEGRATION_SPOKE:antifraud",
                "Anti-fraud spoke unavailable: " + e.getClass().getSimpleName(), false);
        }
    }

    private Map<String, Object> riskPayload(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items) {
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
        return payload;
    }

    private Assessment mapRiskResponse(Map<String, Object> response, String provider, boolean simulated) {
        Map<?, ?> data = response;
        if (response != null && response.get("decision") == null && response.get("data") instanceof Map<?, ?> nested) {
            data = nested;
        }
        if (data == null) {
            return new Assessment(RPC_ERROR, provider, "Risk response is empty", simulated);
        }
        String decision = data.get("decision") == null ? "" : String.valueOf(data.get("decision")).trim().toUpperCase(Locale.ROOT);
        String reason = data.get("reason") == null ? null : String.valueOf(data.get("reason"));
        if (!DECISIONS.contains(decision)) {
            return new Assessment(RPC_ERROR, provider, "Risk provider returned unknown decision", simulated);
        }
        return new Assessment(decision, provider, reason, simulated);
    }

    /** Resolves non-secret credential references (env:/config:/secret:); never persists values. */
    private String resolveCredential(String ref) {
        if (ref.startsWith("env:")) {
            String name = ref.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if ((value == null || value.isBlank()) && environment != null) {
                value = environment.getProperty(name);
            }
            return value;
        }
        if (ref.startsWith("config:") || ref.startsWith("secret:")) {
            String name = ref.substring(ref.indexOf(':') + 1).trim();
            if (name.isEmpty() || environment == null) return null;
            return environment.getProperty(name);
        }
        return null;
    }

    private Assessment callRiskProvider(TransactionScope scope, Order order, String quoteNo, List<OrderItem> items,
                                        String riskUrl, String riskToken) {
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
