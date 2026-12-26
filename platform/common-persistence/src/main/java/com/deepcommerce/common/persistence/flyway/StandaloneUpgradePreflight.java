package com.deepcommerce.common.persistence.flyway;

import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

/** MySQL commits DDL statement by statement. Check all ALTER targets before starting Flyway. */
public final class StandaloneUpgradePreflight {
    private StandaloneUpgradePreflight() {}

    public static void requireLegacyTable(JdbcTemplate jdbc, String table, Set<String> columns,
                                          Set<String> pendingIndexes) {
        var actual = jdbc.queryForList("""
                SELECT LOWER(c.column_name) FROM information_schema.columns c
                JOIN information_schema.tables t USING (table_schema, table_name)
                WHERE c.table_schema = DATABASE() AND c.table_name = ? AND t.table_type = 'BASE TABLE'
                """, String.class, table);
        if (!columns.equals(Set.copyOf(actual))) {
            throw new IllegalStateException("Unexpected legacy columns in " + table + " require manual review");
        }
        if (!pendingIndexes.isEmpty()) {
            var indexes = jdbc.queryForList("""
                    SELECT DISTINCT LOWER(index_name) FROM information_schema.statistics
                    WHERE table_schema = DATABASE() AND table_name = ?
                    """, String.class, table);
            for (String index : indexes) {
                if (pendingIndexes.contains(index)) {
                    throw new IllegalStateException("Existing index " + table + "." + index + " requires manual review");
                }
            }
        }
    }

    public static void requireLegacyEvents(JdbcTemplate jdbc, int applied) {
        if (applied < 2) {
            return;
        }
        var outbox = new HashSet<>(Set.of("id", "aggregate_type", "aggregate_id", "event_type",
                "payload", "destination", "created_at", "processed_at"));
        if (applied >= 3) {
            outbox.addAll(Set.of("event_version", "aggregate_version"));
        }
        requireLegacyTable(jdbc, "outbox_events", outbox,
                Set.of("idx_outbox_event_id", "idx_outbox_tenant", "idx_outbox_lease"));
        requireLegacyTable(jdbc, "consumed_events", Set.of("id", "event_id", "event_type", "handler_name", "created_at"),
                Set.of("idx_inbox_tenant_handler", "idx_inbox_aggregate"));
    }
}
