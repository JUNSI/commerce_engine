package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

/** Only correlated Integration diagnostics have a trusted owner. Never join on legacy vendor names. */
@Service
@ConditionalOnProperty(name = "ce.management.call-metrics.enabled", havingValue = "true")
public class ScopedCallMetrics {
    private static final long HOUR = 3_600_000L;
    private static final String SCOPE = """
            FROM management_call_metrics
            WHERE tenant_id=:tenant AND maison_id=:maison AND market_id=:market AND seller_id=:seller
              AND channel IN (:channels)
            """;
    private static final String VENDOR = " AND vendor=:vendor ";
    private final NamedParameterJdbcTemplate db;

    public ScopedCallMetrics(NamedParameterJdbcTemplate db) {
        this.db = db;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    void record(AdapterDiagnostics.Grant grant, UUID attempt, int status, long durationMs) {
        grant.validate();
        if (status < 200 || status > 599 || durationMs < 0) throw new IllegalArgumentException();
        long now = System.currentTimeMillis();
        db.getJdbcTemplate().update("""
                INSERT INTO management_call_metrics
                  (attempt_id, tenant_id, maison_id, market_id, seller_id, channel, vendor, family,
                   outcome, duration_ms, observed_ms, hour_utc)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, attempt.toString(), bytes(grant.tenant()), bytes(grant.maison()), bytes(grant.market()),
                bytes(grant.seller()), bytes(grant.channel()), bytes(grant.vendor()), grant.family().name(),
                status < 300 ? "SUCCESS" : "FAILED", durationMs, now, now / HOUR);
    }

    private static MapSqlParameterSource filters(String vendor, String permission) {
        var caller = UserContext.get();
        if (caller == null || !ScopeIdentifier.isExact(caller.getUserId())) throw new ResponseStatusException(UNAUTHORIZED);
        var scope = caller.getActiveTransactionScope();
        var channels = caller.getChannelScope();
        if (!caller.hasPermission(permission) || scope == null || !scope.isValid()
                || channels == null || channels.isEmpty() || !channels.stream().allMatch(ScopeIdentifier::isExact)) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        var params = new MapSqlParameterSource()
                .addValue("tenant", bytes(scope.getTenantId())).addValue("maison", bytes(scope.getMaisonId()))
                .addValue("market", bytes(scope.getMarketId())).addValue("seller", bytes(scope.getSellingEntityId()))
                .addValue("channels", channels.stream().map(ScopedCallMetrics::bytes).toList());
        if (vendor != null) {
            if (!ScopeIdentifier.isExact(vendor)) throw new ResponseStatusException(BAD_REQUEST);
            params.addValue("vendor", bytes(vendor));
        }
        return params;
    }

    private static void page(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new ResponseStatusException(BAD_REQUEST);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public PageResult<Map<String, Object>> logs(String vendor, int page, int size) {
        var params = filters(vendor, "ic:mon:view");
        page(page, size);
        String where = SCOPE + (vendor == null ? "" : VENDOR);
        long total = db.queryForObject("SELECT COUNT(*) " + where, params, Long.class);
        long offset = (long) page * size;
        params.addValue("size", size).addValue("offset", offset);
        var rows = db.query("SELECT id, vendor, family, outcome, duration_ms, observed_ms " + where
                        + " ORDER BY observed_ms DESC, id DESC LIMIT :size OFFSET :offset", params,
                (rs, n) -> {
                    String family = rs.getString("family");
                    String outcome = rs.getString("outcome");
                    if (!Set.of("ADAPTER", "CRM").contains(family) || !Set.of("SUCCESS", "FAILED").contains(outcome)) {
                        throw new ResponseStatusException(SERVICE_UNAVAILABLE);
                    }
                    return Map.<String, Object>of("id", rs.getLong("id"),
                        "adapterVendor", new String(rs.getBytes("vendor"), StandardCharsets.UTF_8),
                        "adapterType", family, "method", "POST",
                        "status", outcome, "durationMs", rs.getLong("duration_ms"),
                        "createdAt", Instant.ofEpochMilli(rs.getLong("observed_ms")).toString());
                });
        return new PageResult<>(rows, total, page, size, offset + rows.size() < total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public PageResult<Map<String, Object>> activity(int page, int size) {
        var rows = logs(null, page, size);
        var entries = rows.getData().stream().map(row -> Map.<String, Object>of(
                "timestamp", row.get("createdAt"), "service", row.get("adapterVendor"),
                "level", "SUCCESS".equals(row.get("status")) ? "INFO" : "ERROR",
                "message", "[POST] " + row.get("adapterType") + " -> " + row.get("status"))).toList();
        return new PageResult<>(entries, rows.getTotal(), page, size, rows.getHasNext());
    }

    @Transactional(readOnly = true, timeout = 5)
    public Map<String, Object> aggregate() {
        return db.queryForObject("""
                SELECT COUNT(*) AS calls, COUNT(DISTINCT vendor) AS vendors,
                       COUNT(CASE WHEN outcome='SUCCESS' THEN 1 END) AS successes,
                       COALESCE(ROUND(AVG(duration_ms), 1), 0) AS latency,
                       COALESCE(ROUND(100.0 * AVG(CASE WHEN outcome='SUCCESS' THEN 1 ELSE 0 END), 1), 0) AS rate
                """ + SCOPE, filters(null, "ic:mon:view"), (rs, n) -> Map.of(
                "source", "DIAGNOSTIC_RECEIPTS", "totalAdapters", rs.getLong("vendors"), "totalCalls", rs.getLong("calls"),
                "successCalls", rs.getLong("successes"), "failCalls", rs.getLong("calls") - rs.getLong("successes"),
                "avgLatencyMs", rs.getBigDecimal("latency"), "successRate", rs.getBigDecimal("rate")));
    }

    @Transactional(readOnly = true, timeout = 5)
    public PageResult<Map<String, Object>> windows(String vendor, int page, int size) {
        var params = filters(vendor, "ic:adp:view");
        if (vendor == null) throw new ResponseStatusException(BAD_REQUEST);
        page(page, size);
        // Rank only authorized samples. Keep the latest 24 hourly windows, including tied latencies.
        var rows = db.query("""
                SELECT hour_utc, COUNT(*) AS calls, COUNT(CASE WHEN outcome='SUCCESS' THEN 1 END) AS successes,
                       ROUND(100.0 * AVG(CASE WHEN outcome='SUCCESS' THEN 1 ELSE 0 END), 2) AS rate,
                       ROUND(AVG(duration_ms), 1) AS latency,
                       MAX(CASE WHEN pos = CEIL(samples * 0.99) THEN duration_ms END) AS p99
                FROM (SELECT hour_utc, outcome, duration_ms,
                             ROW_NUMBER() OVER (PARTITION BY hour_utc ORDER BY duration_ms, id) AS pos,
                             COUNT(*) OVER (PARTITION BY hour_utc) AS samples
                """ + SCOPE + VENDOR + ") ranked GROUP BY hour_utc ORDER BY hour_utc DESC LIMIT 24",
                params, (rs, n) -> {
                    long hour = rs.getLong("hour_utc");
                    long calls = rs.getLong("calls");
                    long successes = rs.getLong("successes");
                    long seconds = Math.max(1L, Math.min(3600L, Instant.now().getEpochSecond() - hour * 3600L));
                    return Map.<String, Object>ofEntries(
                            Map.entry("id", hour), Map.entry("adapterVendor", vendor),
                            Map.entry("source", "DIAGNOSTIC_RECEIPTS"),
                            Map.entry("windowStart", Instant.ofEpochMilli(hour * HOUR).toString()),
                            Map.entry("windowEnd", Instant.ofEpochMilli((hour + 1) * HOUR).toString()),
                            Map.entry("totalCalls", calls), Map.entry("successCalls", successes),
                            Map.entry("failureCalls", calls - successes), Map.entry("qps", (double) calls / seconds),
                            Map.entry("successRate", rs.getBigDecimal("rate")),
                            Map.entry("avgLatencyMs", rs.getBigDecimal("latency")),
                            Map.entry("p99LatencyMs", rs.getLong("p99")));
                });
        long offset = (long) page * size;
        return new PageResult<>(rows.stream().skip(offset).limit(size).toList(), rows.size(), page, size,
                offset + size < rows.size());
    }
}
