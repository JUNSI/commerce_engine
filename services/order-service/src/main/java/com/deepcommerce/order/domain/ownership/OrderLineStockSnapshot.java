package com.deepcommerce.order.domain.ownership;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Snapshot of stock reservation at order line level.
 */
@Entity
@Table(name = "order_line_stock_snapshot")
@Data
public class OrderLineStockSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "order_line_id", nullable = false)
    private Long orderLineId;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "reserved_quantity", nullable = false)
    private Integer reservedQuantity = 0;

    @Column(name = "warehouse_id", length = 64)
    private String warehouseId;

    @CreationTimestamp
    @Column(name = "snapshot_at", updatable = false)
    private Instant snapshotAt;
}
