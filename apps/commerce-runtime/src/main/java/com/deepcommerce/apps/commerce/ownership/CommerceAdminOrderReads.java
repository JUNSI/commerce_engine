package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.common.web.dto.OrderReadViews.Filter;
import com.deepcommerce.common.web.dto.OrderReadViews.History;
import com.deepcommerce.common.web.dto.OrderReadViews.Item;
import com.deepcommerce.common.web.dto.OrderReadViews.Summary;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Set;

/** Management-facing order queries executed against Commerce-owned data. */
@Service
@Profile("commerce-api")
class CommerceAdminOrderReads {
    private static final String SCOPED_ORDERS = """
            FROM orders o JOIN order_ownership owned ON owned.order_id = o.id
            WHERE owned.tenant_id = :tenant AND owned.maison_id = :maison
              AND owned.market_id = :market AND owned.selling_legal_entity_id = :seller
              AND CAST(o.channel AS BINARY) IN (:channels) AND o.is_deleted = 0
            """;
    private static final String LIST_FILTERS = """
              AND (:orderNumber IS NULL OR owned.order_no = :orderNumber)
              AND (:status IS NULL OR o.status = :status)
              AND (:customerId IS NULL OR o.customer_id = :customerId)
              AND (:createdFrom IS NULL OR o.created_at >= :createdFrom)
              AND (:createdBefore IS NULL OR o.created_at < :createdBefore)
              AND (:search IS NULL OR LOCATE(LOWER(:search), LOWER(owned.order_no)) > 0
                   OR LOCATE(LOWER(:search), LOWER(o.status)) > 0)
            """;
    private static final String ORDER_COLUMNS = """
            SELECT o.id, owned.order_no, o.status, o.customer_id, o.total_amount,
                   o.currency, o.channel, o.created_at
            """;
    private static final RowMapper<Summary> SUMMARY = (row, index) -> new Summary(
            row.getLong("id"), row.getString("order_no"), row.getString("status"),
            row.getObject("customer_id", Long.class), row.getBigDecimal("total_amount"),
            row.getString("currency"), row.getString("channel"), dateTime(row));
    private final NamedParameterJdbcTemplate jdbc;
    private final CommerceOrderSagaReads sagas;
    private final boolean sagaEnabled;
    private final CommerceOrderLogistics logistics;
    private final boolean logisticsEnabled;

    CommerceAdminOrderReads(NamedParameterJdbcTemplate jdbc, CommerceOrderSagaReads sagas,
                            @Value("${ce.admin-order-read.saga-enabled:false}") boolean sagaEnabled,
                            CommerceOrderLogistics logistics,
                            @Value("${ce.admin-order-read.logistics-enabled:false}") boolean logisticsEnabled) {
        this.jdbc = jdbc;
        this.sagas = sagas;
        this.sagaEnabled = sagaEnabled;
        this.logistics = logistics;
        this.logisticsEnabled = logisticsEnabled;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<Summary> list(TransactionScope scope, Set<String> channels, Set<String> stores, Filter filter) {
        long offset = (long) filter.page() * filter.size();
        var parameters = scope(scope, channels, stores).addValue("status", filter.status()).addValue("search", filter.search())
                .addValue("orderNumber", filter.orderNumber()).addValue("customerId", filter.customerId())
                .addValue("createdFrom", filter.startDate() == null ? null : filter.startDate().atStartOfDay())
                .addValue("createdBefore", filter.endDate() == null ? null : filter.endDate().plusDays(1).atStartOfDay())
                .addValue("limit", filter.size()).addValue("offset", offset);
        var where = scopedOrders(stores) + LIST_FILTERS;
        long total = jdbc.queryForObject("SELECT COUNT(*) " + where, parameters, Long.class);
        String ordering = filter.oldestFirst() ? " ORDER BY o.created_at ASC, o.id ASC" : " ORDER BY o.created_at DESC, o.id DESC";
        var data = jdbc.query(ORDER_COLUMNS + where + ordering + " LIMIT :limit OFFSET :offset", parameters, SUMMARY);
        return new PageResult<>(data, total, filter.page(), filter.size(), offset + data.size() < total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(TransactionScope scope, Set<String> channels, Set<String> stores, long id) {
        var parameters = scope(scope, channels, stores).addValue("id", id);
        var result = jdbc.query(ORDER_COLUMNS.stripTrailing() + ", o.risk_decision " + scopedOrders(stores)
                + " AND o.id = :id", parameters, (row, index) ->
                new OrderHeader(SUMMARY.mapRow(row, index), row.getString("risk_decision")));
        if (result.isEmpty()) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND);
        }
        var header = result.get(0);
        var items = jdbc.query("""
                SELECT id, sku_id, sku_name_snapshot, qty, price_snapshot, line_total, currency
                FROM order_items WHERE order_id = :id ORDER BY line_id, id
                """, parameters, (row, index) -> new Item(row.getLong("id"), row.getString("sku_id"),
                row.getString("sku_name_snapshot"), row.getInt("qty"), row.getBigDecimal("price_snapshot"),
                row.getBigDecimal("line_total"), row.getString("currency")));
        var history = jdbc.query("""
                SELECT id, from_status, to_status, changed_by, change_reason, created_at
                FROM order_status_history WHERE order_id = :id ORDER BY created_at DESC, id DESC
                """, parameters, (row, index) -> new History(row.getLong("id"), row.getString("from_status"),
                row.getString("to_status"), row.getString("changed_by"), row.getString("change_reason"), dateTime(row)));
        var order = header.order();
        return new Detail(order.id(), order.orderNo(), order.status(), order.customerId(), order.totalAmount(),
                order.currency(), order.channel(), order.createdAt(), header.riskDecision(), items, history,
                sagaEnabled ? sagas.read(parameters) : null, logisticsEnabled ? logistics.read(parameters) : null);
    }

    private static String scopedOrders(Set<String> stores) {
        return stores.isEmpty() ? SCOPED_ORDERS : SCOPED_ORDERS + " AND CAST(o.store_code AS BINARY) IN (:stores)\n";
    }

    private static MapSqlParameterSource scope(TransactionScope scope, Set<String> channels, Set<String> stores) {
        return new MapSqlParameterSource().addValue("tenant", scope.tenantId().value())
                .addValue("maison", scope.maisonId().value()).addValue("market", scope.marketId().value())
                .addValue("seller", scope.sellingLegalEntityId().value())
                .addValue("channels", channels).addValue("stores", stores);
    }

    private static String dateTime(ResultSet row) throws SQLException {
        var date = row.getObject("created_at", LocalDateTime.class);
        return date == null ? null : date.toString();
    }

    private record OrderHeader(Summary order, String riskDecision) {}
}
