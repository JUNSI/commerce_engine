package com.deepcommerce.adminbff.infrastructure.mask;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Pattern;

@Component
public class PiiMasker {

    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(1\\d{2})\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("([^@\\s]{1,2})[^@\\s]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern ID_CARD_PATTERN = Pattern.compile("(?<!\\d)(\\d{4})\\d{10}(\\d{3}[\\dXx])(?!\\d)");

    public String maskPhone(String phone) {
        if (phone == null || phone.length() != 11) return phone;
        return PHONE_PATTERN.matcher(phone).replaceAll("$1****$2");
    }

    public String maskEmail(String email) {
        if (email == null || !email.contains("@")) return email;
        return EMAIL_PATTERN.matcher(email).replaceAll("$1****$2");
    }

    public String maskIdCard(String idCard) {
        if (idCard == null || idCard.length() != 18) return idCard;
        return ID_CARD_PATTERN.matcher(idCard).replaceAll("$1**********$2");
    }

    @SuppressWarnings("unchecked")
    public Object maskRecursive(Object obj) {
        if (obj == null) return null;
        if (obj instanceof String str) {
            return maskString(str);
        }
        if (obj instanceof Map<?, ?> map) {
            Map<Object, Object> result = new java.util.LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object key = entry.getKey();
                Object value = entry.getValue();
                if (isPiiKey(key.toString())) {
                    result.put(key, maskValue(key.toString(), value));
                } else {
                    result.put(key, maskRecursive(value));
                }
            }
            return result;
        }
        if (obj instanceof java.util.List<?> list) {
            return list.stream().map(this::maskRecursive).toList();
        }
        return obj;
    }

    private boolean isPiiKey(String key) {
        String lower = key.toLowerCase();
        return lower.contains("phone") || lower.contains("mobile") ||
               lower.contains("email") || lower.contains("idcard") ||
               lower.contains("id_card") || lower.contains("identity");
    }

    private Object maskValue(String key, Object value) {
        if (!(value instanceof String str)) return value;
        String lower = key.toLowerCase();
        if (lower.contains("phone") || lower.contains("mobile")) return maskPhone(str);
        if (lower.contains("email")) return maskEmail(str);
        if (lower.contains("idcard") || lower.contains("id_card") || lower.contains("identity")) return maskIdCard(str);
        return str;
    }

    private String maskString(String str) {
        String masked = PHONE_PATTERN.matcher(str).replaceAll("$1****$2");
        masked = ID_CARD_PATTERN.matcher(masked).replaceAll("$1**********$2");
        masked = EMAIL_PATTERN.matcher(masked).replaceAll("$1****$2");
        return masked;
    }
}
