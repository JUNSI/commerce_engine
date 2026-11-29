package com.deepcommerce.common.persistence.flyway;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** Strict metadata comparison against a checked-in fixture, never a runtime-derived baseline. */
final class LegacySchemaFingerprint {
    private LegacySchemaFingerprint() { }

    static void verify(Connection connection, String owner, Set<String> tables) throws SQLException {
        Properties expected = new Properties();
        try (var input = new ClassPathResource("db/legacy-reference/" + owner + "/v1-shape.properties").getInputStream();
             var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            expected.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException("Missing immutable schema fingerprint for " + owner, e);
        }
        for (String table : tables) {
            Map<String, String> columns = new HashMap<>();
            try (var statement = connection.prepareStatement("SELECT COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,EXTRA,COLUMN_DEFAULT"
                    + " FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?")) {
                statement.setString(1, table);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        String value = rows.getString(5);
                        if (value != null && value.equalsIgnoreCase("current_timestamp(3)")) value = "CURRENT_TIMESTAMP(3)";
                        columns.put(rows.getString(1), rows.getString(2) + "|" + rows.getString(3) + "|"
                                + rows.getString(4).toLowerCase(Locale.ROOT) + "|" + String.valueOf(value));
                    }
                }
            }
            if (!columns.equals(values(expected, table + ".column."))) reject(owner, table, "columns/defaults");
            Map<String, String> indexes = new HashMap<>();
            try (var statement = connection.prepareStatement("SELECT INDEX_NAME,NON_UNIQUE,COLUMN_NAME,COLLATION,IS_VISIBLE,SUB_PART,INDEX_TYPE"
                    + " FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?"
                    + " ORDER BY INDEX_NAME,SEQ_IN_INDEX")) {
                statement.setString(1, table);
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        if (!"A".equals(rows.getString(4)) || !"YES".equals(rows.getString(5))
                                || rows.getObject(6) != null || !"BTREE".equals(rows.getString(7))) {
                            reject(owner, table, "index options/prefix/type");
                        }
                        String name = rows.getString(1);
                        String prefix = indexes.containsKey(name) ? indexes.get(name) + "," : rows.getInt(2) + "|" + rows.getString(7) + "|";
                        indexes.put(name, prefix + rows.getString(3));
                    }
                }
            }
            if (!indexes.equals(values(expected, table + ".index."))) reject(owner, table, "indexes");
            try (var statement = connection.prepareStatement("SELECT ENGINE FROM information_schema.TABLES"
                    + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?")) {
                statement.setString(1, table);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next() || !expected.getProperty(table + ".engine").equals(rows.getString(1))) reject(owner, table, "engine");
                }
            }
        }
    }

    private static Map<String, String> values(Properties properties, String prefix) {
        Map<String, String> result = new HashMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(prefix)) result.put(key.substring(prefix.length()), properties.getProperty(key));
        }
        return result;
    }

    private static void reject(String owner, String table, String detail) {
        throw new IllegalStateException("Canonical migration refused: " + owner + " legacy " + table
                + " does not match the immutable V1 " + detail + " fingerprint");
    }
}
