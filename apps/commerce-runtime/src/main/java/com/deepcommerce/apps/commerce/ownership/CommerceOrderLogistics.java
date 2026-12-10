package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.common.web.dto.OrderReadViews.LogisticsAvailability;
import com.deepcommerce.common.web.dto.OrderReadViews.LogisticsTrace;
import com.deepcommerce.common.web.dto.OrderReadViews.ShipmentObservation;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
@Profile("commerce-api")
class CommerceOrderLogistics {
    private static final int MAX_OBSERVATIONS = 200;
    private static final LogisticsTrace UNAVAILABLE = new LogisticsTrace(LogisticsAvailability.UNAVAILABLE, null);
    private final NamedParameterJdbcTemplate jdbc;

    CommerceOrderLogistics(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    enum Kind { SHIPPED, DELIVERED }

    record Observation(String eventId, String shipmentId, String carrier, Kind kind, LocalDateTime occurredAt) {}

    @Transactional
    public void record(Caller caller, TransactionScope scope, long orderId, String orderNumber, Observation observation) {
        var values = new MapSqlParameterSource().addValue("id", orderId).addValue("number", orderNumber)
                .addValue("tenant", scope.tenantId().value()).addValue("maison", scope.maisonId().value())
                .addValue("market", scope.marketId().value()).addValue("seller", scope.sellingLegalEntityId().value());
        var owned = jdbc.queryForList("""
                SELECT o.id FROM orders o JOIN order_ownership owned ON owned.order_id = o.id
                WHERE o.id = :id AND o.is_deleted = 0 AND CAST(owned.order_no AS BINARY) = CAST(:number AS BINARY)
                  AND owned.tenant_id = :tenant AND owned.maison_id = :maison
                  AND owned.market_id = :market AND owned.selling_legal_entity_id = :seller
                FOR SHARE
                """, values, Long.class);
        if (owned.isEmpty()) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND);
        }
        values.addValue("sourceKey", sourceKey(caller)).addValue("eventId", observation.eventId())
                .addValue("shipment", observation.shipmentId()).addValue("carrier", observation.carrier())
                .addValue("kind", observation.kind().name()).addValue("occurred", observation.occurredAt());
        // A duplicate locks the original row without changing any recorded fact.
        jdbc.update("""
                INSERT INTO order_logistics_observation (order_id, tenant_id, maison_id, market_id,
                    selling_legal_entity_id, source_key, event_id, shipment_id, carrier, event_kind, occurred_at)
                VALUES (:id, :tenant, :maison, :market, :seller, :sourceKey, :eventId, :shipment, :carrier, :kind, :occurred)
                ON DUPLICATE KEY UPDATE id = id
                """, values);
        var recorded = jdbc.queryForObject("""
                SELECT order_id, maison_id, market_id, selling_legal_entity_id, shipment_id, carrier, event_kind, occurred_at
                FROM order_logistics_observation WHERE tenant_id = :tenant AND source_key = :sourceKey AND event_id = :eventId
                FOR UPDATE
                """, values, (row, index) -> new Receipt(row.getLong("order_id"), row.getString("maison_id"),
                        row.getString("market_id"), row.getString("selling_legal_entity_id"),
                        new Observation(observation.eventId(), row.getString("shipment_id"), row.getString("carrier"),
                                Kind.valueOf(row.getString("event_kind")), row.getObject("occurred_at", LocalDateTime.class))));
        var expected = new Receipt(orderId, scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), observation);
        if (!expected.equals(recorded)) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
    }

    LogisticsTrace read(MapSqlParameterSource scope) {
        try {
            var observations = jdbc.query("""
                    SELECT shipment_id, carrier, event_kind, occurred_at FROM order_logistics_observation
                    WHERE order_id = :id AND tenant_id = :tenant AND maison_id = :maison
                      AND market_id = :market AND selling_legal_entity_id = :seller
                    ORDER BY occurred_at DESC, id DESC LIMIT :observationLimit
                    """, scope.addValue("observationLimit", MAX_OBSERVATIONS + 1),
                    (row, index) -> new ShipmentObservation(row.getString("shipment_id"), row.getString("carrier"),
                            row.getString("event_kind"), row.getObject("occurred_at", LocalDateTime.class)
                                    .toInstant(ZoneOffset.UTC).toString()));
            if (observations.size() > MAX_OBSERVATIONS) {
                return UNAVAILABLE;
            }
            return observations.isEmpty() ? new LogisticsTrace(LogisticsAvailability.NO_OBSERVATIONS, List.of())
                    : new LogisticsTrace(LogisticsAvailability.AVAILABLE, observations);
        } catch (DataAccessException unavailable) {
            return UNAVAILABLE;
        }
    }

    private static byte[] sourceKey(Caller caller) {
        try {
            // The configured service grant excludes control characters from all three identities.
            var principal = String.join("\0", caller.issuer(), caller.audience(), caller.subject());
            return MessageDigest.getInstance("SHA-256").digest(principal.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required for provider identity", impossible);
        }
    }

    private record Receipt(long orderId, String maison, String market, String seller, Observation observation) {}
}
