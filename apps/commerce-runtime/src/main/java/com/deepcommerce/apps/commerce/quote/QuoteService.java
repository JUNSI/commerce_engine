package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
import java.util.Set;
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
        private String cartId;
        private String checkoutCartId;
        private List<String> checkoutLineIds;
        private List<QuoteItemRequest> items;
        /** R2.6 optional customization attributes (string key/value); rejected when the module is disabled. */
        private Map<String, String> customization;
    }

    @Data
    public static class QuoteItemRequest {
        private String sku;
        private Integer quantity;
        private BigDecimal price;
        private String checkoutLineId;
        private String masterLineId;
        /** R2.6 optional line-level customization attributes (string key/value). */
        private Map<String, String> customization;
    }

    private final PriceBookRepository priceBookRepository;
    private final QuoteRepository quoteRepository;
    private final QuoteLineRepository quoteLineRepository;
    private final CartRepository cartRepository;
    private final CartOwnershipRepository cartOwnershipRepository;
    private final CartItemRepository cartItemRepository;
    private final TraceService traceService;
    private final RuntimePolicyService runtimePolicyService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    private com.deepcommerce.apps.commerce.customization.CustomizationService customizationService;

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.quote.expiry-minutes:15}")
    private long expiryMinutes;

    @Value("${ce.quote.enforce:false}")
    private boolean quoteEnforce;

    public Map<String, Object> createQuote(CommerceIdentityVerifier.Caller caller, QuoteRequest request) {
        return createQuote(caller, request, null);
    }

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
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote request is required");
        }
        Map<String, String> quoteCustomization = gateCustomization("quote", request.getCustomization());
        PreparedQuote prepared = inTransaction(() -> prepareQuote(scope, request));
        // Remote policy lookup happens outside the database transaction.
        RuntimePolicyService.Snapshot policy = runtimePolicyService.requireActiveSnapshot(scope, authorization);
        return inTransaction(() -> persistQuote(scope, request, prepared, policy, quoteCustomization));
    }

    /**
     * R2.6 fail-closed customization gate. When the customization module bean is absent
     * (e.g. plain unit construction) any supplied customization is rejected as disabled.
     */
    private Map<String, String> gateCustomization(String context, Map<String, String> customization) {
        if (customizationService != null) {
            return customizationService.requireAllowed(context, customization);
        }
        if (customization != null && !customization.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization module disabled");
        }
        return null;
    }

    private String customizationJson(Map<String, String> customization) {
        if (customization == null || customization.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(customization);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize customization", e);
        }
    }

    private Map<String, String> readCustomization(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read customization", e);
        }
    }

    private <T> T inTransaction(java.util.function.Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        return new TransactionTemplate(transactionManager).execute(status -> action.get());
    }

    private record PreparedQuote(CartBinding binding, List<QuoteLine> lines, BigDecimal total,
                                 String resolvedCurrency, String priceSourceVersion, String channel,
                                 String currency) {
    }

    private PreparedQuote prepareQuote(TransactionScope scope, QuoteRequest request) {
        CartBinding binding = resolveCartBinding(scope, request);
        List<QuoteItemRequest> requestedItems = resolveRequestedItems(request, binding);
        if (requestedItems.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "At least one quote line is required");
        }
        String channel = request.getChannel() == null || request.getChannel().isBlank() ? "WEB" : request.getChannel().trim();
        String currency = request.getCurrency() == null ? null : request.getCurrency().trim().toUpperCase();

        List<QuoteLine> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        String resolvedCurrency = null;
        String priceSourceVersion = null;
        for (QuoteItemRequest item : requestedItems) {
            if (item == null || item.getSku() == null || item.getSku().isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote line SKU is required");
            }
            Map<String, String> itemCustomization =
                gateCustomization("quote line " + item.getSku(), item.getCustomization());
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
            CartItem boundLine = binding == null ? null : binding.findLine(item);
            String checkoutLineId = item.getCheckoutLineId() != null && !item.getCheckoutLineId().isBlank()
                ? item.getCheckoutLineId().trim()
                : (boundLine == null ? null : boundLine.getLineId());
            String masterLineId = item.getMasterLineId() != null && !item.getMasterLineId().isBlank()
                ? item.getMasterLineId().trim()
                : (boundLine == null ? null : boundLine.getMasterCartLineId());
            if (binding != null && boundLine == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Quote line does not belong to the bound cart: " + item.getSku());
            }
            if (binding != null && item.getQuantity() > boundLine.getQty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Quote quantity exceeds bound cart line quantity for SKU: " + item.getSku());
            }
            String linePriceVersion = price.getPriceVersion() == null || price.getPriceVersion().isBlank()
                ? "v1" : price.getPriceVersion().trim();
            if (priceSourceVersion == null) {
                priceSourceVersion = linePriceVersion;
            } else if (!priceSourceVersion.equals(linePriceVersion)) {
                priceSourceVersion = "mixed";
            }
            String roundingMode = "HALF_UP";
            BigDecimal lineTotal = price.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()))
                .setScale(2, RoundingMode.valueOf(roundingMode));
            Map<String, Object> breakdown = new LinkedHashMap<>();
            breakdown.put("baseUnitPrice", price.getUnitPrice());
            breakdown.put("quantity", item.getQuantity());
            breakdown.put("extended", lineTotal);
            breakdown.put("currency", price.getCurrency());
            breakdown.put("roundingMode", roundingMode);
            String breakdownJson;
            try {
                breakdownJson = objectMapper.writeValueAsString(breakdown);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize price breakdown", e);
            }
            QuoteLine line = new QuoteLine();
            line.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            line.setSku(price.getSku());
            line.setProductName(price.getProductName());
            line.setQuantity(item.getQuantity());
            line.setUnitPrice(price.getUnitPrice());
            line.setLineTotal(lineTotal);
            line.setCurrency(price.getCurrency());
            line.setPriceSource(price.getSource());
            line.setPriceVersion(linePriceVersion);
            line.setRoundingMode(roundingMode);
            line.setCheckoutLineId(checkoutLineId);
            line.setMasterLineId(masterLineId);
            line.setBreakdownJson(breakdownJson);
            line.setCustomizationJson(customizationJson(itemCustomization));
            lines.add(line);
            total = total.add(lineTotal);
        }
        total = total.setScale(2, RoundingMode.HALF_UP);
        if (currency != null && !currency.isBlank() && !currency.equalsIgnoreCase(resolvedCurrency)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency does not match trusted price source");
        }

        return new PreparedQuote(binding, lines, total, resolvedCurrency, priceSourceVersion, channel, currency);
    }

    private Map<String, Object> persistQuote(TransactionScope scope, QuoteRequest request,
                                             PreparedQuote prepared, RuntimePolicyService.Snapshot policy,
                                             Map<String, String> quoteCustomization) {
                LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(Math.max(expiryMinutes, 1));
        String quoteNo = "QTE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();

        List<QuoteLine> lines = prepared.lines();
        BigDecimal total = prepared.total();
        String resolvedCurrency = prepared.resolvedCurrency();
        String priceSourceVersion = prepared.priceSourceVersion();
        String channel = prepared.channel();
        CartBinding binding = prepared.binding();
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
        quote.setCartId(binding == null ? trimToNull(request.getCartId()) : binding.cartId());
        quote.setCheckoutCartId(binding == null ? trimToNull(request.getCheckoutCartId()) : binding.checkoutCartId());
        quote.setCurrency(resolvedCurrency);
        quote.setTotalAmount(total);
        quote.setStatus("ACTIVE");
        quote.setSource("TRUSTED_PRICE_BOOK");
        quote.setPriceSourceVersion(priceSourceVersion == null ? "v1" : priceSourceVersion);
        quote.setRoundingMode("HALF_UP");
        quote.setExpiresAt(expiresAt);
        quote.setPolicyReleaseId(policy.releaseNo());
        quote.setPolicyVersion(policy.contentHash());
        quote.setPolicyManifestJson(policy.manifestJson());
        quote.setPolicyManifestSignature(policy.manifestSignature());
        quote.setPolicyExpiresAt(policy.expiresAt());
        quote.setPolicyVerifiedAt(policy.verifiedAt());
        quote.setPolicySource(policy.source());
        quote.setCustomizationJson(customizationJson(quoteCustomization));

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("quoteNo", quoteNo);
        snapshot.put("tenantId", scope.getTenantId());
        snapshot.put("maisonId", quote.getMaisonId());
        snapshot.put("cartId", quote.getCartId());
        snapshot.put("checkoutCartId", quote.getCheckoutCartId());
        snapshot.put("priceSource", quote.getSource());
        snapshot.put("priceSourceVersion", quote.getPriceSourceVersion());
        snapshot.put("roundingMode", quote.getRoundingMode());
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
        snapshot.put("policyManifestSignature", quote.getPolicyManifestSignature());
        snapshot.put("policyExpiresAt", quote.getPolicyExpiresAt() == null ? null : quote.getPolicyExpiresAt().toString());
        snapshot.put("policyVerifiedAt", quote.getPolicyVerifiedAt() == null ? null : quote.getPolicyVerifiedAt().toString());
        snapshot.put("policySource", quote.getPolicySource());
        if (quoteCustomization != null) {
            snapshot.put("customization", quoteCustomization);
        }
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
            m.put("priceVersion", line.getPriceVersion());
            m.put("roundingMode", line.getRoundingMode());
            m.put("checkoutLineId", line.getCheckoutLineId());
            m.put("masterLineId", line.getMasterLineId());
            m.put("breakdown", line.getBreakdownJson());
            if (line.getCustomizationJson() != null) {
                m.put("customization", readCustomization(line.getCustomizationJson()));
            }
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
        details.put("policyExpiresAt", saved.getPolicyExpiresAt() == null ? null : saved.getPolicyExpiresAt().toString());
        details.put("policySource", saved.getPolicySource());
        details.put("cartId", saved.getCartId());
        details.put("checkoutCartId", saved.getCheckoutCartId());
        details.put("priceSource", saved.getSource());
        details.put("priceSourceVersion", saved.getPriceSourceVersion());
        details.put("roundingMode", saved.getRoundingMode());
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
            row.put("priceVersion", item.getPriceVersion());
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
        view.put("cartId", quote.getCartId());
        view.put("checkoutCartId", quote.getCheckoutCartId());
        view.put("currency", quote.getCurrency());
        view.put("totalAmount", quote.getTotalAmount());
        view.put("status", quote.getStatus());
        view.put("source", quote.getSource());
        view.put("priceSource", quote.getSource());
        view.put("priceSourceVersion", quote.getPriceSourceVersion());
        view.put("roundingMode", quote.getRoundingMode());
        view.put("expiresAt", quote.getExpiresAt());
        view.put("policyReleaseId", quote.getPolicyReleaseId());
        view.put("policyVersion", quote.getPolicyVersion());
        view.put("policyManifestSignature", quote.getPolicyManifestSignature());
        view.put("policyExpiresAt", quote.getPolicyExpiresAt());
        view.put("policyVerifiedAt", quote.getPolicyVerifiedAt());
        view.put("policySource", quote.getPolicySource());
        view.put("contentHash", quote.getContentHash());
        view.put("createdAt", quote.getCreatedAt());
        if (quote.getCustomizationJson() != null) {
            view.put("customization", readCustomization(quote.getCustomizationJson()));
        }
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
            m.put("priceVersion", line.getPriceVersion());
            m.put("roundingMode", line.getRoundingMode());
            m.put("checkoutLineId", line.getCheckoutLineId());
            m.put("masterLineId", line.getMasterLineId());
            m.put("breakdown", line.getBreakdownJson());
            if (line.getCustomizationJson() != null) {
                m.put("customization", readCustomization(line.getCustomizationJson()));
            }
            lineViews.add(m);
        }
        view.put("lines", lineViews);
        return view;
    }

    private record CartBinding(String cartId, String checkoutCartId,
                               Map<String, CartItem> linesById, Map<String, CartItem> linesBySku) {
        CartItem findLine(QuoteItemRequest item) {
            if (item.getCheckoutLineId() != null && !item.getCheckoutLineId().isBlank()) {
                CartItem byId = linesById.get(item.getCheckoutLineId().trim());
                if (byId != null && byId.getSkuId() != null && byId.getSkuId().equals(item.getSku().trim())) {
                    return byId;
                }
                return null;
            }
            CartItem bySku = linesBySku.get(item.getSku().trim());
            if (bySku != null && (item.getQuantity() == null || item.getQuantity() <= bySku.getQty())) {
                return bySku;
            }
            return null;
        }
    }

    private CartBinding resolveCartBinding(TransactionScope scope, QuoteRequest request) {
        String cartNo = trimToNull(request.getCartId());
        String checkoutCartNo = trimToNull(request.getCheckoutCartId());
        if (cartNo == null && checkoutCartNo == null) {
            if (request.getCheckoutLineIds() != null && !request.getCheckoutLineIds().isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "checkoutLineIds require checkoutCartId or cartId");
            }
            return null;
        }
        Cart checkoutCart = null;
        if (checkoutCartNo != null) {
            checkoutCart = cartRepository.findByCartNo(checkoutCartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Checkout cart not found: " + checkoutCartNo));
            assertCartOwnership(checkoutCart, scope, request.getCustomerId());
            if (checkoutCart.getType() != null && !"Checkout".equalsIgnoreCase(checkoutCart.getType())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "checkoutCartId must reference a checkout cart");
            }
        }
        String effectiveMasterCartNo = cartNo;
        if (cartNo != null) {
            Cart masterCart = cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
            assertCartOwnership(masterCart, scope, request.getCustomerId());
            if (checkoutCart != null && checkoutCart.getMasterCartId() != null
                && !cartNo.equals(checkoutCart.getMasterCartId())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Checkout cart does not belong to the provided master cart");
            }
            if (checkoutCart != null && effectiveMasterCartNo == null) {
                effectiveMasterCartNo = cartNo;
            }
        }
        Cart bindingCart = checkoutCart != null ? checkoutCart : cartRepository.findByCartNo(cartNo)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
        if (checkoutCart != null && effectiveMasterCartNo == null) {
            effectiveMasterCartNo = trimToNull(checkoutCart.getMasterCartId());
        }
        List<CartItem> openLines = cartItemRepository.findByCartIdAndLineStatus(bindingCart.getId(), "Open");
        if (openLines.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Bound cart has no open lines to quote");
        }
        Set<String> selectedIds = request.getCheckoutLineIds() == null ? Set.of()
            : request.getCheckoutLineIds().stream().filter(id -> id != null && !id.isBlank())
                .map(String::trim).collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        Map<String, CartItem> byId = new LinkedHashMap<>();
        Map<String, CartItem> bySku = new LinkedHashMap<>();
        for (CartItem line : openLines) {
            if (!selectedIds.isEmpty() && !selectedIds.contains(line.getLineId())) {
                continue;
            }
            byId.put(line.getLineId(), line);
            bySku.putIfAbsent(line.getSkuId(), line);
        }
        if (!selectedIds.isEmpty()) {
            for (String id : selectedIds) {
                if (!byId.containsKey(id)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Selected checkout line is not open in the bound cart: " + id);
                }
            }
        }
        if (byId.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Bound cart has no selectable lines to quote");
        }
        return new CartBinding(effectiveMasterCartNo, checkoutCart == null ? null : checkoutCart.getCartNo(),
            byId, bySku);
    }

    private void assertCartOwnership(Cart cart, TransactionScope scope, String requestCustomerId) {
        CartOwnership ownership = cartOwnershipRepository.findByCartId(cart.getId())
            .orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN, "Cart ownership record not found"));
        if (!equalsNullableScope(scope.getTenantId(), ownership.getTenantId())
            || !equalsNullableScope(scope.getMaisonId(), ownership.getMaisonId())
            || !equalsNullableScope(scope.getMarketId(), ownership.getMarketId())
            || !equalsNullableScope(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current ownership scope");
        }
        if (requestCustomerId != null && !requestCustomerId.isBlank()
            && cart.getCustomerId() != null && !cart.getCustomerId().isBlank()
            && !requestCustomerId.trim().equals(cart.getCustomerId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the requested customer");
        }
    }

    private static boolean equalsNullableScope(String scopeValue, String recordValue) {
        if (scopeValue == null || scopeValue.isBlank()) {
            return true;
        }
        return scopeValue.equals(recordValue);
    }

    private List<QuoteItemRequest> resolveRequestedItems(QuoteRequest request, CartBinding binding) {
        if (request.getItems() != null && !request.getItems().isEmpty()) {
            return request.getItems();
        }
        if (binding == null) {
            return List.of();
        }
        List<QuoteItemRequest> derived = new ArrayList<>();
        for (CartItem line : binding.linesById().values()) {
            QuoteItemRequest item = new QuoteItemRequest();
            item.setSku(line.getSkuId());
            item.setQuantity(line.getQty());
            item.setCheckoutLineId(line.getLineId());
            item.setMasterLineId(line.getMasterCartLineId());
            derived.add(item);
        }
        return derived;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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
