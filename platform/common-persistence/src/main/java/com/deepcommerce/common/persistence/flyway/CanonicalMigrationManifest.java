package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import java.util.Set;

/** Explicit support boundary, not permission to infer ownership from an application name. */
public final class CanonicalMigrationManifest {
    public static final String OWNER = "store-service";
    static final String OUTBOX_MIGRATION_SCRIPT = "V2__reliable_outbox.sql";
    static final String INBOX_MIGRATION_SCRIPT = "V3__atomic_inbox.sql";
    public static final String HISTORY_TABLE = "ce_schema_history";
    public static final String OWNERSHIP_TABLE = "ce_schema_owner";
    public static final int STORE_V1_CHECKSUM = -900773356;
    public static final String ADOPTION_DESCRIPTION = "verified_store_v1_adoption";
    public static final int ORDER_V1_CHECKSUM = 266885677;
    public static final String ORDER_OWNER = "order-service";

    record Definition(String owner, int legacyChecksum, String canonicalScript, String adoptionDescription,
                      Set<String> legacyTables, Set<String> domainTables) { }

    private CanonicalMigrationManifest() { }

    public static void requireOwner(String owner) {
        definition(owner);
    }

    static Definition definition(String owner) {
        if (OWNER.equals(owner)) return new Definition(OWNER, STORE_V1_CHECKSUM, "V1__store_schema.sql",
                ADOPTION_DESCRIPTION, Set.of("stores"), Set.of("stores"));
        if (ORDER_OWNER.equals(owner)) return new Definition(ORDER_OWNER, ORDER_V1_CHECKSUM, "V1__order_schema.sql",
                "verified_order_v1_adoption", Set.of("orders", "order_items", "order_idempotency"),
                Set.of("orders", "order_items", "order_idempotency", "order_item_services", "order_payments",
                        "order_status_history", "order_edits", "order_comments"));
        throw new IllegalArgumentException("No canonical migration path for owner: " + owner
                + ". Only explicitly declared P0-01 fixtures are supported; legacy migration is not inferred.");
    }

    public static void configure(FluentConfiguration configuration, String owner) {
        requireOwner(owner);
        configuration.locations("classpath:db/ce-migration/" + owner)
                .table(HISTORY_TABLE)
                .baselineOnMigrate(false)
                .baselineVersion("0")
                .baselineDescription(definition(owner).adoptionDescription())
                .cleanDisabled(true)
                .validateOnMigrate(true)
                .target("latest")
                .outOfOrder(false)
                .failOnMissingLocations(true)
                .ignoreMigrationPatterns(new String[0]);
    }
}
