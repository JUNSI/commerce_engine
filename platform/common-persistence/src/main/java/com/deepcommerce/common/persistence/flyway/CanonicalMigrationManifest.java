package com.deepcommerce.common.persistence.flyway;

import java.util.*;

/**
 * Canonical manifest of required migrations for each application domain.
 * Used by harness to validate migration completeness.
 */
public class CanonicalMigrationManifest {

    private static final Map<String, List<String>> REQUIRED = Map.of(
            "commerce", List.of(
                    "V1__application_platform.sql",
                    "V22__order_ownership.sql",
                    "V23__cart_and_order_line_ownership.sql",
                    "V27__saga_instance_ownership.sql"
            ),
            "payment", List.of(
                    "V1__application_platform.sql",
                    "V4__payment_and_refund_ownership.sql"
            )
    );

    public List<String> requiredFor(String application) {
        return REQUIRED.getOrDefault(application, Collections.emptyList());
    }
}
