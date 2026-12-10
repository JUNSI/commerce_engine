package com.deepcommerce.contracts;

/**
 * Validates that generated proto classes conform to canonical package naming:
 * com.deepcommerce.{domain}.v1.*
 */
public final class ProtoCompatibilityChecker {
    private static final String CANONICAL_PACKAGE_PATTERN = "^com\\.deepcommerce\\.[a-z]+\\.v1\\..*";

    public static boolean isCanonicalPackage(String className) {
        return className.matches(CANONICAL_PACKAGE_PATTERN);
    }

    public static void requireCanonical(String className) {
        if (!isCanonicalPackage(className)) {
            throw new IllegalArgumentException(
                "Proto class " + className + " does not follow canonical naming com.deepcommerce.{domain}.v1.*. " +
                "Legacy packages com.deepcommerce.proto.* are deprecated and will be removed in a future release."
            );
        }
    }
}
