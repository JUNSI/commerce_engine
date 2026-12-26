package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

/** Management read model only. Readiness and grants are separate from the rows in a published snapshot. */
@Service
@ConditionalOnProperty(name = "ce.management.reconciliation.enabled", havingValue = "true")
public class ScopedReconciliation {
    private static final Set<String> STATES = Set.of("MISSING", "PENDING", "MATCHED", "DISCREPANCY", "CONFIRMED", "ADJUSTED", "CLOSED");
    private static final String GRANTS = """
            FROM management_recon_grants g
            LEFT JOIN management_recon_heads h ON h.tenant_id=g.tenant_id AND h.maison_id=g.maison_id
              AND h.market_id=g.market_id AND h.seller_id=g.seller_id AND h.channel=g.channel AND h.vendor=g.vendor
            WHERE g.subject_id=:subject AND g.tenant_id=:tenant AND g.maison_id=:maison
              AND g.market_id=:market AND g.seller_id=:seller AND g.channel IN (:channels)
            """;
    private static final String ROWS = " FROM management_recon_rows r JOIN (SELECT g.channel, g.vendor, h.snapshot_id "
            + GRANTS + """
            ) a ON r.channel=a.channel AND r.vendor=a.vendor AND r.snapshot_id=a.snapshot_id
            WHERE r.tenant_id=:tenant AND r.maison_id=:maison AND r.market_id=:market AND r.seller_id=:seller
            """;
    private final NamedParameterJdbcTemplate db;

    public ScopedReconciliation(NamedParameterJdbcTemplate db) { this.db = db; }

    public record Row(long id, String reconciliationNo, String channel, String adapterVendor, String orderNo,
                      String currency, String platformAmount, String channelAmount, String diffAmount,
                      String status, String matchState, String observedAt, Set<String> allowedActions) {}

    private MapSqlParameterSource authorized() {
        var caller = UserContext.get();
        if (caller == null || !ScopeIdentifier.isExact(caller.getUserId())) throw new ResponseStatusException(UNAUTHORIZED);
        var scope = caller.getActiveTransactionScope();
        var channels = caller.getChannelScope();
        if (!caller.hasPermission("ic:rec:handle") || scope == null || !scope.isValid()
                || channels == null || channels.isEmpty() || !channels.stream().allMatch(ScopeIdentifier::isExact))
            throw new ResponseStatusException(FORBIDDEN);
        var params = new MapSqlParameterSource("subject", caller.getUserId().getBytes(UTF_8))
                .addValue("tenant", scope.getTenantId().getBytes(UTF_8)).addValue("maison", scope.getMaisonId().getBytes(UTF_8))
                .addValue("market", scope.getMarketId().getBytes(UTF_8)).addValue("seller", scope.getSellingEntityId().getBytes(UTF_8))
                .addValue("channels", channels.stream().map(c -> c.getBytes(UTF_8)).toList());
        var ready = db.query("SELECT CASE WHEN h.snapshot_id IS NOT NULL AND h.valid_until > CURRENT_TIMESTAMP(6) "
                + "THEN 1 ELSE 0 END " + GRANTS, params, (rs, n) -> rs.getInt(1));
        if (ready.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        if (ready.contains(0)) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        return params;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public long discrepancies() {
        return db.queryForObject("SELECT COUNT(*)" + ROWS + " AND r.state_code='DISCREPANCY'", authorized(), Long.class);
    }

    public static void addKpi(Map<String, Object> target, Optional<ScopedReconciliation> reader) {
        target.remove("discrepancyRecords");
        try {
            long count = reader.orElseThrow(() -> new ResponseStatusException(SERVICE_UNAVAILABLE)).discrepancies();
            target.put("discrepancyRecords", count);
            target.put("discrepancyRecordsStatus", "AVAILABLE");
        } catch (ResponseStatusException failure) {
            if (failure.getStatusCode().value() != 503) throw failure;
            target.put("discrepancyRecordsStatus", "UNAVAILABLE");
        } catch (DataAccessException | TransactionException unavailable) {
            target.put("discrepancyRecordsStatus", "UNAVAILABLE");
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public PageResult<Row> list(String status, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (status != null && !STATES.contains(status)))
            throw new ResponseStatusException(BAD_REQUEST);
        var params = authorized();
        String where = ROWS;
        if (status != null) {
            params.addValue("status", status);
            where += " AND r.state_code=:status";
        }
        long total = db.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        long offset = (long) page * size;
        params.addValue("offset", offset).addValue("size", size);
        var rows = db.query("""
                SELECT r.id, r.reconciliation_no, r.channel, r.vendor, r.order_no, r.currency,
                       r.platform_amount, r.channel_amount, r.diff_amount, r.state_code, r.match_state, r.observed_ms
                """ + where + " ORDER BY r.id DESC LIMIT :size OFFSET :offset", params, (rs, n) ->
                new Row(rs.getLong(1), rs.getString(2), new String(rs.getBytes(3), UTF_8), new String(rs.getBytes(4), UTF_8),
                        rs.getString(5), rs.getString(6), rs.getBigDecimal(7).toPlainString(),
                        rs.getBigDecimal(8).toPlainString(), rs.getBigDecimal(9).toPlainString(), rs.getString(10), rs.getString(11),
                        java.time.Instant.ofEpochMilli(rs.getLong(12)).toString(), Set.of()));
        return new PageResult<>(rows, total, page, size, offset + rows.size() < total);
    }
}
