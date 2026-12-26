package com.deepcommerce.platform.ownership;

/** Exact identifiers shared by authorization, configuration and persisted order projections. */
public final class ScopeIdentifier {
    private ScopeIdentifier() {}

    /** The literal "default" is a legacy tenant fallback, never a trusted tenant assignment. */
    public static boolean isTenant(String value) {
        return isExact(value) && !"default".equals(value);
    }

    /** Preserve case and spelling. Reject malformed UTF-16 before conversion to utf8mb4. */
    public static boolean isExact(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && !value.contains("*")
                && value.codePointCount(0, value.length()) <= 64
                && value.codePoints().noneMatch(cp -> Character.isISOControl(cp)
                        || Character.getType(cp) == Character.SURROGATE);
    }
}
