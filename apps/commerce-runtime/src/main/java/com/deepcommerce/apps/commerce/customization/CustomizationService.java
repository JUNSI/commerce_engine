package com.deepcommerce.apps.commerce.customization;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * R2.6 product customization gate. Customization is an optional string key/value map
 * carried by quote requests and quote lines.
 *
 * <p>Fail-closed: {@code ce.customization.enabled=false} (default) rejects any request
 * that carries customization with INVALID_REQUEST "customization module disabled".
 * When enabled, entries are validated and persisted to the quote/line attributes and
 * echoed back in quote and order responses. Price/quantity validation is unchanged.</p>
 */
@Service
public class CustomizationService {

    public static final int MAX_ENTRIES = 20;
    public static final int MAX_KEY_LENGTH = 64;
    public static final int MAX_VALUE_LENGTH = 512;

    @Value("${ce.customization.enabled:false}")
    private boolean enabled;

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Returns a normalized copy of the customization map, or null when absent.
     * Throws INVALID_REQUEST when the module is disabled but customization was supplied.
     */
    public Map<String, String> requireAllowed(String context, Map<String, String> customization) {
        if (customization == null || customization.isEmpty()) {
            return null;
        }
        if (!enabled) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "customization module disabled");
        }
        if (customization.size() > MAX_ENTRIES) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "customization supports at most " + MAX_ENTRIES + " entries (" + context + ")");
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : customization.entrySet()) {
            String key = entry.getKey() == null ? null : entry.getKey().trim();
            if (key == null || key.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization keys must not be blank (" + context + ")");
            }
            if (key.length() > MAX_KEY_LENGTH) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization key exceeds " + MAX_KEY_LENGTH + " characters (" + context + ")");
            }
            String value = entry.getValue();
            if (value == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization values must be strings (" + context + ", key=" + key + ")");
            }
            if (value.length() > MAX_VALUE_LENGTH) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customization value exceeds " + MAX_VALUE_LENGTH + " characters (" + context + ", key=" + key + ")");
            }
            normalized.put(key, value);
        }
        return normalized;
    }
}
