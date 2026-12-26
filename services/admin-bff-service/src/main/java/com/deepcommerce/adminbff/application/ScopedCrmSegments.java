package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

/** Management definitions only. No audience evaluation, external delivery or membership attribution. */
@Service
@ConditionalOnProperty(name = "ce.management.crm-segments.enabled", havingValue = "true")
@Transactional(isolation = Isolation.REPEATABLE_READ)
public class ScopedCrmSegments {
    private static final String WORKSPACE = """
            WHERE tenant_id=:tenant AND maison_id=:maison AND market_id=:market
              AND seller_id=:seller AND vendor=:vendor
            """;
    private static final String SCOPE = WORKSPACE + " AND channel=:channel ";
    private static final String SELECT = """
            SELECT id, segment_id, name, description, segment_type, criteria, active, revision, created_at, updated_at
            FROM management_crm_segments
            """ + SCOPE;
    private final NamedParameterJdbcTemplate db;

    public ScopedCrmSegments(NamedParameterJdbcTemplate db) {
        this.db = db;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private MapSqlParameterSource authorize(String vendor, boolean edit) {
        var caller = UserContext.get();
        if (caller == null || !ScopeIdentifier.isExact(caller.getUserId())) throw new ResponseStatusException(UNAUTHORIZED);
        var scope = caller.getActiveTransactionScope();
        var channels = caller.getChannelScope();
        if (!caller.hasPermission(edit ? "ic:adp:edit" : "ic:adp:view")
                || scope == null || !scope.isValid() || channels == null || channels.isEmpty()
                || !channels.stream().allMatch(ScopeIdentifier::isExact)) throw new ResponseStatusException(FORBIDDEN);
        if (!ScopeIdentifier.isExact(vendor)) throw invalid();
        var params = new MapSqlParameterSource()
                .addValue("subject", bytes(caller.getUserId())).addValue("tenant", bytes(scope.getTenantId()))
                .addValue("maison", bytes(scope.getMaisonId())).addValue("market", bytes(scope.getMarketId()))
                .addValue("seller", bytes(scope.getSellingEntityId())).addValue("vendor", bytes(vendor))
                .addValue("channels", channels.stream().map(ScopedCrmSegments::bytes).toList());
        // A vendor-only route must resolve to the same unique channel for both reads and writes.
        var grants = db.query("SELECT channel, can_edit FROM management_crm_segment_grants " + WORKSPACE
                        + " AND subject_id=:subject AND channel IN (:channels) LIMIT 2" + (edit ? " FOR UPDATE" : ""),
                params, (rs, n) -> Map.entry(rs.getBytes("channel"), rs.getInt("can_edit") == 1));
        if (grants.size() != 1 || (edit && !grants.get(0).getValue())) throw new ResponseStatusException(FORBIDDEN);
        return params.addValue("channel", grants.get(0).getKey());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<Map<String, Object>> list(String vendor, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw invalid();
        var params = authorize(vendor, false);
        long total = db.queryForObject("SELECT COUNT(*) FROM management_crm_segments " + SCOPE, params, Long.class);
        long offset = (long) page * size;
        params.addValue("size", size).addValue("offset", offset);
        var rows = db.query(SELECT + " ORDER BY name, id LIMIT :size OFFSET :offset", params, mapper(vendor));
        return new PageResult<>(rows, total, page, size, offset + rows.size() < total);
    }

    private static org.springframework.jdbc.core.RowMapper<Map<String, Object>> mapper(String vendor) {
        return (rs, n) -> {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", rs.getLong("id"));
            result.put("vendor", vendor);
            result.put("segmentId", new String(rs.getBytes("segment_id"), StandardCharsets.UTF_8));
            result.put("name", rs.getString("name"));
            result.put("description", rs.getString("description"));
            result.put("segmentType", rs.getString("segment_type"));
            result.put("criteria", rs.getString("criteria"));
            result.put("active", rs.getBoolean("active"));
            result.put("revision", rs.getLong("revision"));
            result.put("createdAt", rs.getTimestamp("created_at").toLocalDateTime());
            result.put("updatedAt", rs.getTimestamp("updated_at").toLocalDateTime());
            return result;
        };
    }

    private static String text(Object value, int limit, boolean required) {
        if (value == null && !required) return null;
        if (!(value instanceof String s) || (required && (s.isBlank() || !s.equals(s.strip())))
                || s.codePointCount(0, s.length()) > limit || s.codePoints().anyMatch(cp ->
                Character.isISOControl(cp) || Character.getType(cp) == Character.SURROGATE)) throw invalid();
        return s;
    }

    private static MapSqlParameterSource definition(MapSqlParameterSource params, Map<String, Object> body) {
        if (!Set.of("segmentId", "name", "description", "segmentType", "criteria", "active")
                .containsAll(body.keySet())) throw invalid();
        var segment = text(body.get("segmentId"), 128, true);
        var type = text(body.getOrDefault("segmentType", "TAG"), 32, true);
        if (segment.contains("*") || !Set.of("TAG", "SEGMENT", "LIST", "GROUP").contains(type)
                || !(body.getOrDefault("active", true) instanceof Boolean active)) throw invalid();
        return params.addValue("segment", bytes(segment)).addValue("name", text(body.get("name"), 128, true))
                .addValue("description", text(body.get("description"), 512, false)).addValue("type", type)
                .addValue("criteria", text(body.get("criteria"), 2000, false)).addValue("active", active);
    }

    public Map<String, Object> create(String vendor, Map<String, Object> body) {
        var params = definition(authorize(vendor, true), body);
        try {
            db.update("""
                    INSERT INTO management_crm_segments
                        (tenant_id, maison_id, market_id, seller_id, vendor, channel,
                         segment_id, name, description, segment_type, criteria, active)
                    VALUES (:tenant, :maison, :market, :seller, :vendor, :channel,
                            :segment, :name, :description, :type, :criteria, :active)
                    """, params);
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(CONFLICT);
        }
        return db.queryForObject(SELECT + " AND segment_id=:segment", params, mapper(vendor));
    }

    private MapSqlParameterSource current(String vendor, long id, long revision) {
        if (id < 1 || revision < 1 || revision == Long.MAX_VALUE) throw invalid();
        var params = authorize(vendor, true).addValue("id", id).addValue("revision", revision);
        var versions = db.queryForList("SELECT revision FROM management_crm_segments " + SCOPE
                + " AND id=:id FOR UPDATE", params, Long.class);
        if (versions.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        if (versions.get(0) != revision) throw new ResponseStatusException(CONFLICT);
        return params;
    }

    public Map<String, Object> replace(String vendor, long id, long revision, Map<String, Object> body) {
        var params = definition(current(vendor, id, revision), body);
        try {
            int count = db.update("""
                    UPDATE management_crm_segments SET segment_id=:segment, name=:name, description=:description,
                        segment_type=:type, criteria=:criteria, active=:active, revision=revision+1,
                        updated_at=CURRENT_TIMESTAMP(6)
                    """ + SCOPE + " AND id=:id AND revision=:revision", params);
            if (count != 1) throw new ResponseStatusException(CONFLICT);
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(CONFLICT);
        }
        return db.queryForObject(SELECT + " AND id=:id", params, mapper(vendor));
    }

    public void delete(String vendor, long id, long revision) {
        var params = current(vendor, id, revision);
        if (db.update("DELETE FROM management_crm_segments " + SCOPE
                + " AND id=:id AND revision=:revision", params) != 1) throw new ResponseStatusException(CONFLICT);
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(BAD_REQUEST); }
}
