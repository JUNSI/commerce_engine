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
                    "V27__saga_instance_ownership.sql",
                    "V37__mysql_event_tables.sql",
                    "V38__commerce_mapped_tables.sql",
                    "V39__ownership_principal_keys.sql",
                    "V40__checkout_cart_lineage.sql",
                    "V41__checkout_quote_snapshot.sql",
                    "V42__order_checkout_quote.sql",
                    "V43__scoped_command_receipt.sql",
                    "V44__checkout_invoice_request.sql"
            ),
            "integration", List.of(
                    "V1__application_platform.sql",
                    "V2__transport_message_audit.sql",
                    "V3__transport_reconciliation.sql",
                    "V4__reliable_outbox.sql",
                    "V5__atomic_inbox.sql",
                    "V6__inbox_cursor_identity.sql"
            ),
            "management", List.of(
                    "V1__application_platform.sql",
                    "V2__configuration_and_approval.sql",
                    "V3__administrative_governance.sql",
                    "V4__reliable_outbox.sql",
                    "V5__tenant_configuration_drafts.sql",
                    "V6__atomic_inbox.sql",
                    "V7__inbox_cursor_identity.sql"
            ),
            "payment", List.of(
                    "V1__application_platform.sql",
                    "V4__payment_and_refund_ownership.sql",
                    "V8__payment_domain.sql"
            )
    );

    public List<String> requiredFor(String application) {
        return REQUIRED.getOrDefault(application, Collections.emptyList());
    }
}
