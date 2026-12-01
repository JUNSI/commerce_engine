package com.deepcommerce.order.domain.ownership;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "order_line_stock_snapshot")
public class OrderLineStockSnapshot {
    @Id
    @Column(name = "order_item_id", updatable = false)
    private Long orderItemId;

    @Column(name = "order_id", updatable = false, nullable = false)
    private Long orderId;

    @Column(name = "stock_owner_id", updatable = false, nullable = false, length = 128)
    private String stockOwnerId;

    @Column(name = "stock_node_id", updatable = false, nullable = false, length = 128)
    private String stockNodeId;

    @Column(name = "external_reservation_id", updatable = false, length = 128)
    private String externalReservationId;

    @Version
    private Long version;

    protected OrderLineStockSnapshot() {
    }

    public OrderLineStockSnapshot(Long orderItemId, Long orderId, OrderLineStockReference reference) {
        this.orderItemId = Objects.requireNonNull(orderItemId, "orderItemId");
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        stockOwnerId = reference.stockOwnerId();
        stockNodeId = reference.stockNodeId();
        externalReservationId = reference.externalReservationId();
    }

    OrderLineStockReference reference() {
        return new OrderLineStockReference(stockOwnerId, stockNodeId, externalReservationId);
    }
}
