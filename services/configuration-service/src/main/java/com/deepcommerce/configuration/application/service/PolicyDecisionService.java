package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.repository.PolicyReleaseRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic, side-effect-free policy decision point (PDP).
 * Evaluates active/draft policy content by scope/channel/customer tier/amount.
 */
@Service
@RequiredArgsConstructor
public class PolicyDecisionService {

    @Data
    public static class DecisionRequest {
        private String tenantId;
        private String maisonId;
        private String marketId;
        private String sellingEntityId;
        private String channel;
        private String channelInstance;
        private String storeCode;
        private String customerTier;
        private String customerType;
        private String region;
        private String sku;
        private BigDecimal price;
        private Integer quantity;
        private String currency;
        private String paymentMethod;
        private String saleType;
        private String draftReleaseNo;
        private String previewReleaseNo;
        private String previewContentJson;
    }

    private final PolicyReleaseService policyReleaseService;
    private final PolicyReleaseRepository policyReleaseRepository;
    private final WorkspaceService workspaceService;
    private final ObjectMapper objectMapper;

    public Map<String, Object> evaluate(DecisionRequest request, String headerTenant) {
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Decision request is required");
        }
        String requestedTenant = firstNonBlank(request.getTenantId());
        String header = firstNonBlank(headerTenant);
        if (header != null && requestedTenant != null && !header.equals(requestedTenant)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Decision request tenant does not match authenticated tenant scope");
        }
        String tenantId = firstNonBlank(requestedTenant, header, "maison-a");
        if ("group".equalsIgnoreCase(tenantId)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace does not evaluate Maison commercial policies");
        }
        String maisonId = firstNonBlank(request.getMaisonId(), tenantId);
        String channel = firstNonBlank(request.getChannel(), "web").toLowerCase();
        String tier = firstNonBlank(request.getCustomerTier(), "standard").toLowerCase();
        String region = firstNonBlank(request.getRegion(), "CN").toUpperCase();
        String currency = firstNonBlank(request.getCurrency(), "CNY").toUpperCase();
        int quantity = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        BigDecimal price = request.getPrice() == null ? BigDecimal.ZERO : request.getPrice();
        BigDecimal basePrice = price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);

        String overrideReleaseNo = firstNonBlank(request.getDraftReleaseNo(), request.getPreviewReleaseNo());
        String inlinePreviewContent = firstNonBlank(request.getPreviewContentJson());
        PolicyRelease release = null;
        boolean simulation = overrideReleaseNo != null || inlinePreviewContent != null;
        JsonNode content;
        String source;
        String releaseId;
        String policyVersion;
        if (overrideReleaseNo != null) {
            release = policyReleaseRepository.findByReleaseNo(overrideReleaseNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Policy release not found: " + overrideReleaseNo));
            if (!tenantId.equals(release.getTenantId())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Policy release belongs to another tenant");
            }
            try {
                content = objectMapper.readTree(release.getContentJson());
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Active policy content is not valid JSON");
            }
            source = "RELEASE";
            releaseId = release.getReleaseNo();
            policyVersion = release.getContentHash();
        } else if (inlinePreviewContent != null) {
            try {
                content = objectMapper.readTree(inlinePreviewContent);
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Preview policy content is not valid JSON");
            }
            if (content == null || !content.isObject() || content.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Preview policy content must be a non-empty JSON object");
            }
            source = "INLINE_PREVIEW";
            releaseId = "UNSAVED_DRAFT";
            try {
                policyVersion = PolicyCrypto.contentHash(inlinePreviewContent);
            } catch (RuntimeException e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Preview policy content is not valid JSON");
            }
        } else {
            java.util.Optional<PolicyRelease> scoped = policyReleaseService.findActiveScoped(
                tenantId, maisonId, request.getMarketId(), request.getSellingEntityId(),
                request.getChannel(), request.getStoreCode());
            if ((scoped == null || scoped.isEmpty())
                && (request.getStoreCode() == null || request.getStoreCode().isBlank())) {
                scoped = policyReleaseService.findActive(tenantId, maisonId,
                    request.getMarketId(), request.getSellingEntityId());
            }
            release = scoped.orElse(null);
            if (release == null) {
                throw new DcException(DcErrorCode.NOT_FOUND,
                    "No trusted active policy release for scope " + tenantId + "/" + maisonId
                        + "; refusing to fall back to built-in defaults");
            }
            try {
                content = objectMapper.readTree(release.getContentJson());
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Active policy content is not valid JSON");
            }
            source = "RELEASE";
            releaseId = release.getReleaseNo();
            policyVersion = release.getContentHash();
        }

        JsonNode payment = content.path("payment");
        JsonNode discount = content.path("discount");
        List<String> matchedChannels = new ArrayList<>();
        for (String ch : List.of("web", "crc", "retail")) {
            boolean enabled = payment.path("channels").has(ch) && payment.path("channels").path(ch).asBoolean(false);
            if (enabled) matchedChannels.add(ch);
        }
        List<String> allowedMethods = new ArrayList<>();
        if (payment.path("allowedMethods").isArray()) {
            payment.path("allowedMethods").forEach(n -> allowedMethods.add(n.asText()));
        }
        BigDecimal maxAmount = payment.has("maxAmount") ? payment.path("maxAmount").decimalValue() : null;
        String policyCurrency = payment.hasNonNull("currency") ? payment.path("currency").asText() : currency;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("policyReleaseId", releaseId);
        result.put("policyVersion", policyVersion);
        result.put("source", source);
        result.put("simulation", simulation);
        result.put("evaluatedAt", Instant.now().toString());
        result.put("tenantId", tenantId);
        result.put("maisonId", maisonId);
        result.put("channel", channel);
        result.put("customerTier", tier);
        result.put("currency", currency);
        result.put("allowedPaymentMethods", allowedMethods);
        result.put("maxAmount", maxAmount);
        result.put("matchedChannels", matchedChannels);
        result.put("channelConflict", "crc".equals(channel) && !"CN".equals(region));
        result.put("basePrice", basePrice);
        result.put("finalPrice", basePrice);
        result.put("discountRate", 0.0);

        boolean channelEnabled = payment.path("channels").has(channel) && payment.path("channels").path(channel).asBoolean(true);
        String channelReason = null;
        if (!channelEnabled) {
            channelReason = "Channel " + channel + " is disabled by policy for payments";
        }
        if (maxAmount != null && basePrice.compareTo(maxAmount) > 0) {
            channelReason = "Amount " + basePrice + " exceeds policy maximum " + maxAmount;
        }
        if (request.getPaymentMethod() != null && !request.getPaymentMethod().isBlank()
            && !allowedMethods.isEmpty()
            && allowedMethods.stream().noneMatch(m -> m.equalsIgnoreCase(request.getPaymentMethod()))) {
            channelReason = "Payment method " + request.getPaymentMethod() + " is not allowed by policy";
        }
        if (policyCurrency != null && !policyCurrency.isBlank()
            && !policyCurrency.equalsIgnoreCase(currency)) {
            channelReason = "Currency " + currency + " does not match policy currency " + policyCurrency;
        }
        if (channelReason != null) {
            result.put("eligible", false);
            result.put("policyId", releaseId);
            result.put("policyName", "Payment/Channel Policy");
            result.put("reason", channelReason);
            result.put("restriction", "See effective channel policy");
            return result;
        }

        boolean retailAllowed = discount.path("retailAllowed").asBoolean(false);
        if ("retail".equals(channel) && !retailAllowed) {
            result.put("eligible", false);
            result.put("policyId", releaseId);
            result.put("policyName", "Retail Channel Policy");
            result.put("reason", "Retail channel does not support online promotional discounts");
            result.put("restriction", "Please use in-store POS system for retail discounts");
            return result;
        }

        double rate = 0.0;
        if (discount.path("tiers").has(tier)) {
            rate = discount.path("tiers").path(tier).asDouble(0.0);
        }
        boolean channelInDiscount = false;
        if (discount.path("channels").isArray()) {
            for (JsonNode ch : discount.path("channels")) {
                if (channel.equalsIgnoreCase(ch.asText())) {
                    channelInDiscount = true;
                    break;
                }
            }
        }
        double maxRate = discount.has("maxRate") ? discount.path("maxRate").asDouble(0.20) : 0.20;
        rate = Math.min(rate, maxRate);

        if (rate > 0 && channelInDiscount) {
            BigDecimal discountAmount = basePrice.multiply(BigDecimal.valueOf(rate)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal finalPrice = basePrice.subtract(discountAmount).max(BigDecimal.ZERO);
            result.put("eligible", true);
            result.put("policyId", "DISC-" + tier.toUpperCase() + "-" + releaseId);
            result.put("policyName", capitalize(tier) + " Member Discount");
            result.put("reason", "Customer tier " + tier + " qualifies for "
                + (rate * 100) + "% discount on " + channel + " channel (policy " + releaseId + ")");
            result.put("restriction", "Not applicable to limited edition items");
            result.put("discountRate", rate);
            result.put("finalPrice", finalPrice);
            return result;
        }

        result.put("eligible", false);
        result.put("policyId", "BASE-" + releaseId);
        result.put("policyName", "Base Pricing Policy");
        result.put("reason", "Standard pricing applies — no promotional discount matched (policy " + releaseId + ")");
        result.put("restriction", "Minimum order amount ¥500 for free shipping");
        return result;
    }

    public Map<String, Object> compare(DecisionRequest request, String headerTenant) {
        DecisionRequest baselineRequest = new DecisionRequest();
        org.springframework.beans.BeanUtils.copyProperties(request, baselineRequest);
        baselineRequest.setDraftReleaseNo(null);
        baselineRequest.setPreviewReleaseNo(null);
        baselineRequest.setPreviewContentJson(null);
        Map<String, Object> baseline = evaluate(baselineRequest, headerTenant);

        DecisionRequest draftRequest = new DecisionRequest();
        org.springframework.beans.BeanUtils.copyProperties(request, draftRequest);
        String draftNo = firstNonBlank(request.getDraftReleaseNo(), request.getPreviewReleaseNo());
        if (draftNo != null) {
            draftRequest.setDraftReleaseNo(draftNo);
            draftRequest.setPreviewReleaseNo(null);
            draftRequest.setPreviewContentJson(null);
        } else {
            draftRequest.setDraftReleaseNo(null);
            draftRequest.setPreviewReleaseNo(null);
        }
        Map<String, Object> draft = evaluate(draftRequest, headerTenant);
        List<Map<String, Object>> differences = new ArrayList<>();
        for (String key : List.of("eligible", "policyName", "policyId", "discountRate", "finalPrice")) {
            Object b = baseline.get(key);
            Object d = draft.get(key);
            boolean changed = b == null ? d != null : !b.equals(d);
            Map<String, Object> diff = new LinkedHashMap<>();
            diff.put("field", key);
            diff.put("baseline", b);
            diff.put("draft", d);
            diff.put("changed", changed);
            differences.add(diff);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("baseline", baseline);
        result.put("draft", draft);
        result.put("differences", differences);
        result.put("simulation", true);
        result.put("sideEffects", "NONE");
        return result;
    }

    private static String capitalize(String value) {
        if (value == null || value.isEmpty()) return value;
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
