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

import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

/** Read-only Management projection. Each grant is for one subject and one concrete order. */
@Service
@ConditionalOnProperty(name = "ce.management.order-trace.enabled", havingValue = "true")
public class ScopedOrderTrace {
    private final NamedParameterJdbcTemplate db;

    public ScopedOrderTrace(NamedParameterJdbcTemplate db) { this.db = db; }

    public enum Decision { ALLOW, ALLOW_WITH_LIMIT, PENDING, DENY }
    public enum Reason { CONFIRMED, REFUSED, OUT_OF_STOCK, AUTHORIZATION_ERROR, CONFIGURATION_ERROR,
        UNKNOWN_RESULT, RISK_REVIEW, TIMEOUT, UNAVAILABLE, INVALID_EVIDENCE, POLICY_UNAVAILABLE,
        OUTSIDE_LIMIT, CACHE_UNUSABLE, DISPLAY_ONLY, BASKET_ONLY, NO_STOCK_PROMISE }
    public enum Outcome { CONFIRMED, REFUSED, UNKNOWN, NOT_SENT }
    public enum State { DRAFT, PENDING, CONFIRMED, CANCELLED, FAILED }
    public record Entry(long sequence, UUID attemptId, UUID quoteId, String releaseId, UUID ruleId,
                        UUID connectionId, Decision decision, Reason reason, Outcome externalResult, State orderState) {}

    private static final String ORDER = """
            WHERE tenant_id=:tenant AND maison_id=:maison AND market_id=:market AND seller_id=:seller
              AND order_ref=:ref
            """;
    private static final String HISTORY = " FROM management_order_trace " + ORDER + " AND channel=:channel ";

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public PageResult<Entry> read(String reference, int page, int size) {
        var caller = UserContext.get();
        if (caller == null || !ScopeIdentifier.isExact(caller.getUserId())) throw new ResponseStatusException(UNAUTHORIZED);
        var scope = caller.getActiveTransactionScope();
        var channels = caller.getChannelScope();
        if (!caller.hasPermission("oc:order:view") || !caller.hasPermission("sc:audit:view")
                || scope == null || !scope.isValid() || channels == null || channels.isEmpty()
                || !channels.stream().allMatch(ScopeIdentifier::isExact)) throw new ResponseStatusException(FORBIDDEN);
        if (reference == null || !reference.matches("[A-Za-z0-9_-]{1,64}") || page < 0 || size < 1 || size > 100)
            throw new ResponseStatusException(BAD_REQUEST);

        var params = new MapSqlParameterSource("subject", caller.getUserId().getBytes(UTF_8))
                .addValue("tenant", scope.getTenantId().getBytes(UTF_8)).addValue("maison", scope.getMaisonId().getBytes(UTF_8))
                .addValue("market", scope.getMarketId().getBytes(UTF_8)).addValue("seller", scope.getSellingEntityId().getBytes(UTF_8))
                .addValue("ref", reference.getBytes(UTF_8))
                .addValue("channels", channels.stream().map(c -> c.getBytes(UTF_8)).toList());
        var grants = db.query("SELECT channel FROM management_order_trace_grants " + ORDER
                + " AND subject_id=:subject AND channel IN (:channels) LIMIT 2", params, (rs, n) -> rs.getBytes(1));
        if (grants.size() != 1) throw new ResponseStatusException(NOT_FOUND);
        params.addValue("channel", grants.get(0));
        long total = db.queryForObject("SELECT COUNT(*)" + HISTORY, params, Long.class);
        if (total == 0) throw new ResponseStatusException(NOT_FOUND);
        long offset = (long) page * size;
        params.addValue("size", size).addValue("offset", offset);
        var rows = db.query("""
                SELECT event_seq, attempt_id, quote_id, release_id, rule_id, connection_id,
                       decision_code, reason_code, external_result, order_state
                """ + HISTORY + " ORDER BY event_seq LIMIT :size OFFSET :offset", params, (rs, n) -> {
            String version = rs.getString("release_id");
            if (version == null || !version.matches("[0-9a-f]{64}")) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
            try {
                return new Entry(rs.getLong("event_seq"), UUID.fromString(rs.getString("attempt_id")),
                        UUID.fromString(rs.getString("quote_id")), version, UUID.fromString(rs.getString("rule_id")),
                        UUID.fromString(rs.getString("connection_id")), Decision.valueOf(rs.getString("decision_code")),
                        Reason.valueOf(rs.getString("reason_code")), Outcome.valueOf(rs.getString("external_result")),
                        State.valueOf(rs.getString("order_state")));
            } catch (IllegalArgumentException | NullPointerException malformed) {
                throw new ResponseStatusException(SERVICE_UNAVAILABLE);
            }
        });
        return new PageResult<>(rows, total, page, size, offset + rows.size() < total);
    }
}
