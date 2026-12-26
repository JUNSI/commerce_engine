package com.deepcommerce.payment.application.callback;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Locale;

public final class CallbackPayloadUtils {

    private CallbackPayloadUtils() {
    }

    public static String normalizeProvider(String provider) {
        if (provider == null) {
            return "";
        }
        String normalized = provider.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (normalized) {
            case "wechat", "wechat-pay", "wechatpay", "wxpay" -> "wechat";
            case "alipay", "ali-pay" -> "alipay";
            case "unionpay", "union-pay" -> "unionpay";
            case "cod", "cash-on-delivery" -> "cod";
            default -> normalized;
        };
    }

    public static JsonNode parseObject(ObjectMapper objectMapper, String provider, String payload) {
        if (payload == null || payload.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, provider + " callback payload is required");
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            if (node == null || !node.isObject()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid " + provider + " callback payload");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid " + provider + " callback payload");
        }
    }

    public static String text(JsonNode node, String... fields) {
        if (node == null) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && !value.isNull() && !value.isObject() && !value.isArray()) {
                String text = value.asText();
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    public static BigDecimal decimal(JsonNode node, String... fields) {
        if (node == null) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull() || value.isObject() || value.isArray()) {
                continue;
            }
            String raw = value.asText();
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                return new BigDecimal(raw.trim());
            } catch (NumberFormatException ignored) {
                // try the next field
            }
        }
        return null;
    }

    public static BigDecimal centsToAmount(BigDecimal cents) {
        return cents == null ? null : cents.movePointLeft(2);
    }

    public static String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return null;
        }
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "156" -> "CNY";
            case "840" -> "USD";
            case "978" -> "EUR";
            default -> normalized;
        };
    }

    public static String eventKey(String provider, String paymentNo, String targetStatus,
                                  String thirdPartyTxId, String payloadHash) {
        String normalizedProvider = normalizeProvider(provider);
        String status = targetStatus == null || targetStatus.isBlank()
            ? "IGNORED" : targetStatus.trim().toUpperCase(Locale.ROOT);
        String discriminator = thirdPartyTxId != null && !thirdPartyTxId.isBlank()
            ? thirdPartyTxId.trim()
            : (payloadHash != null ? payloadHash : "unknown");
        String key = normalizedProvider + ":" + (paymentNo == null ? "unknown" : paymentNo)
            + ":" + status + ":" + discriminator;
        if (key.length() > 191) {
            key = normalizedProvider + ":" + (paymentNo == null ? "unknown" : paymentNo)
                + ":" + status + ":" + PaymentCallbackVerifier.sha256(key);
        }
        return key;
    }
}
