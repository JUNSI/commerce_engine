package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class QuoteService {

    @Data
    public static class QuoteRequest {
        private String channel;
        private String channelInstance;
        private String storeCode;
        private String boutiqueCode;
        private String customerId;
        private String customerTier;
        private String currency;
        private String marketId;
        private String sellingEntityId;
        private String paymentMethod;
        private List<QuoteItemRequest> items;
    }

    @Data
    public static class QuoteItemRequest {
        private String sku;
        private Integer quantity;
        private BigDecimal price;
    }

    private final PriceBookRepository priceBookRepository;
    private final QuoteRepository quoteRepository;
    private final QuoteLineRepository quoteLineRepository;
    private final TraceService traceService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.quote.expiry-minutes:15}")
    private long expiryMinutes;

    @Value("${ce.quote.enforce:false}")
    private boolean quoteEnforce;

    @Value("${ce.management.url:}")
    private String managementUrl;

    @Transactional
    public Map<String, Object> createQuote(CommerceIdentityVerifier.Caller caller, QuoteRequest request) {
        return createQuote(caller, request, null);
    }

    @Transactional
    public Map<String, Object> createQuote(CommerceIdentityVerifier.Caller caller, QuoteRequest request,
                                           String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        if (!scope.getTenantId().equals(caller.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope does not match authenticated caller");
        }
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()
            || "group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot create commercial quotes; switch to a Maison workspace");
        }
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "At least one quote line is required");
        }
        String channel = request.getChannel() == null || request.getChannel().isBlank() ? "WEB" : request.getChannel().trim();
        String currency = request.getCurrency() == null ? null : request.getCurrency().trim().toUpperCase();

        List<QuoteLine> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        String resolvedCurrency = null;
        for (QuoteItemRequest item : request.getItems()) {
            if (item == null || item.getSku() == null || item.getSku().isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote line SKU is required");
            }
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote line quantity must be positive");
            }
            PriceBook price = priceBookRepository.findBySkuAndActiveTrue(item.getSku().trim())
                .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST,
                    "No trusted price source configured for SKU: " + item.getSku()));
            if (item.getPrice() != null && item.getPrice().compareTo(price.getUnitPrice()) != 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Quoted price does not match trusted price source for SKU: " + item.getSku());
            }
            if (resolvedCurrency == null) {
                resolvedCurrency = price.getCurrency();
            } else if (!resolvedCurrency.equalsIgnoreCase(price.getCurrency())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "All quote lines must use the same currency");
            }
            QuoteLine line = new QuoteLine();
            line.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            line.setSku(price.getSku());
            line.setProductName(price.getProductName());
            line.setQuantity(item.getQuantity());
            line.setUnitPrice(price.getUnitPrice());
            line.setLineTotal(price.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())).setScale(2, RoundingMode.HALF_UP));
            line.setCurrency(price.getCurrency());
            line.setPriceSource(price.getSource());
            lines.add(line);
            total = total.add(line.getLineTotal());
        }
        total = total.setScale(2, RoundingMode.HALF_UP);
        if (currency != null && !currency.isBlank() && !currency.equalsIgnoreCase(resolvedCurrency)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency does not match trusted price source");
        }

        Map<String, String> policy = lookupPolicy(scope.getTenantId(),
            scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId(), authorization);
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(Math.max(expiryMinutes, 1));
        String quoteNo = "QTE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();

        Quote quote = new Quote();
        quote.setQuoteNo(quoteNo);
        quote.setTenantId(scope.getTenantId());
        quote.setMaisonId(scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId());
        quote.setMarketId(scope.getMarketId());
        quote.setSellingEntityId(scope.getSellingEntityId());
        quote.setChannel(channel);
        quote.setChannelInstance(request.getChannelInstance());
        quote.setStoreCode(request.getStoreCode());
        quote.setBoutiqueCode(request.getBoutiqueCode());
        quote.setCustomerId(request.getCustomerId());
        quote.setCustomerTier(request.getCustomerTier() == null ? "standard" : request.getCustomerTier());
        quote.setCurrency(resolvedCurrency);
        quote.setTotalAmount(total);
        quote.setStatus("ACTIVE");
        quote.setSource("TRUSTED_PRICE_BOOK");
        quote.setExpiresAt(expiresAt);
        quote.setPolicyReleaseId(policy.get("policyReleaseId"));
        quote.setPolicyVersion(policy.get("policyVersion"));

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("quoteNo", quoteNo);
        snapshot.put("tenantId", scope.getTenantId());
        snapshot.put("maisonId", quote.getMaisonId());
        snapshot.put("channel", channel);
        snapshot.put("channelInstance", request.getChannelInstance());
        snapshot.put("storeCode", request.getStoreCode());
        snapshot.put("boutiqueCode", request.getBoutiqueCode());
        snapshot.put("customerId", request.getCustomerId());
        snapshot.put("customerTier", quote.getCustomerTier());
        snapshot.put("currency", resolvedCurrency);
        snapshot.put("totalAmount", total);
        snapshot.put("expiresAt", expiresAt.toString());
        snapshot.put("policyReleaseId", quote.getPolicyReleaseId());
        snapshot.put("policyVersion", quote.getPolicyVersion());
        List<Map<String, Object>> lineViews = lines.stream().map(line -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("lineId", line.getLineId());
            m.put("sku", line.getSku());
            m.put("productName", line.getProductName());
            m.put("quantity", line.getQuantity());
            m.put("unitPrice", line.getUnitPrice());
            m.put("lineTotal", line.getLineTotal());
            m.put("currency", line.getCurrency());
            m.put("priceSource", line.getPriceSource());
            return m;
        }).toList();
        snapshot.put("lines", lineViews);
        String snapshotJson;
        try {
            snapshotJson = objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize quote snapshot", e);
        }
        quote.setSnapshotJson(snapshotJson);
        quote.setContentHash(sha256(snapshotJson));
        Quote saved = quoteRepository.save(quote);
        lines.forEach(line -> line.setQuoteId(saved.getId()));
        quoteLineRepository.saveAll(lines);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sku", lines.get(0).getSku());
        details.put("qty", lines.get(0).getQuantity());
        details.put("unitPrice", lines.get(0).getUnitPrice());
        details.put("totalAmount", total);
        details.put("currency", resolvedCurrency);
        details.put("policyReleaseId", saved.getPolicyReleaseId());
        details.put("policyVersion", saved.getPolicyVersion());
        traceService.record(scope.getTenantId(), quoteNo, "commerce-runtime", "Quote", "quote",
            "success", "Trusted quote generated", details);
        return toView(saved, lines);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listPriceBook() {
        String tenantId = TransactionScopeContext.require().getTenantId();
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot read commercial price data");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PriceBook item : priceBookRepository.findAll()) {
            if (!Boolean.TRUE.equals(item.getActive())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sku", item.getSku());
            row.put("productName", item.getProductName());
            row.put("currency", item.getCurrency());
            row.put("unitPrice", item.getUnitPrice());
            row.put("source", item.getSource());
            rows.add(row);
        }
        rows.sort((a, b) -> String.valueOf(a.get("sku")).compareTo(String.valueOf(b.get("sku"))));
        return rows;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getQuote(String tenantId, String quoteNo) {
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot read commercial quote details");
        }
        Quote quote = quoteRepository.findByTenantIdAndQuoteNo(tenantId, quoteNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Quote not found: " + quoteNo));
        return toView(quote, quoteLineRepository.findByQuoteId(quote.getId()));
    }

    public Map<String, Object> toView(Quote quote, List<QuoteLine> lines) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", quote.getId());
        view.put("quoteNo", quote.getQuoteNo());
        view.put("tenantId", quote.getTenantId());
        view.put("maisonId", quote.getMaisonId());
        view.put("channel", quote.getChannel());
        view.put("channelInstance", quote.getChannelInstance());
        view.put("storeCode", quote.getStoreCode());
        view.put("customerId", quote.getCustomerId());
        view.put("customerTier", quote.getCustomerTier());
        view.put("currency", quote.getCurrency());
        view.put("totalAmount", quote.getTotalAmount());
        view.put("status", quote.getStatus());
        view.put("source", quote.getSource());
        view.put("expiresAt", quote.getExpiresAt());
        view.put("policyReleaseId", quote.getPolicyReleaseId());
        view.put("policyVersion", quote.getPolicyVersion());
        view.put("contentHash", quote.getContentHash());
        view.put("createdAt", quote.getCreatedAt());
        List<Map<String, Object>> lineViews = new ArrayList<>();
        for (QuoteLine line : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("lineId", line.getLineId());
            m.put("sku", line.getSku());
            m.put("productName", line.getProductName());
            m.put("quantity", line.getQuantity());
            m.put("unitPrice", line.getUnitPrice());
            m.put("lineTotal", line.getLineTotal());
            m.put("currency", line.getCurrency());
            m.put("priceSource", line.getPriceSource());
            lineViews.add(m);
        }
        view.put("lines", lineViews);
        return view;
    }

    private Map<String, String> lookupPolicy(String tenantId, String maisonId, String authorization) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("policyReleaseId", "UNRESOLVED");
        result.put("policyVersion", "builtin");
        if (managementUrl == null || managementUrl.isBlank()) {
            return result;
        }
        try {
            String base = managementUrl.replaceAll("/+$", "");
            String url = base + "/api/v1/policy-releases/active?tenantId=" + tenantId + "&maisonId=" + maisonId;
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(2))
                .header("X-CE-Tenant-Id", tenantId)
                .header("X-CE-Maison-Id", maisonId);
            if (authorization != null && !authorization.isBlank()) {
                requestBuilder.header("Authorization", authorization);
            }
            HttpRequest request = requestBuilder.GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode data = objectMapper.readTree(response.body()).path("data");
                if (!data.isMissingNode() && !data.isNull()) {
                    String releaseNo = data.path("releaseNo").asText(null);
                    String hash = data.path("contentHash").asText(null);
                    if (releaseNo != null && !releaseNo.isBlank()) result.put("policyReleaseId", releaseNo);
                    if (hash != null && !hash.isBlank()) result.put("policyVersion", hash);
                }
            }
        } catch (Exception e) {
            log.debug("Policy snapshot lookup unavailable: {}", e.getMessage());
        }
        return result;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
