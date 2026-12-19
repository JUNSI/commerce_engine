package com.deepcommerce.order.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@Entity
@Table(name = "order_items")
@EqualsAndHashCode(callSuper = true)
public class OrderItem extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "line_id", nullable = false)
    private String lineId;

    @Column(name = "sku_id", nullable = false)
    private String skuId;

    @Column(name = "sku_name_snapshot")
    private String skuNameSnapshot;

    @Column(nullable = false)
    private Integer qty;

    @Column(name = "price_snapshot")
    private BigDecimal priceSnapshot;

    @Column(name = "line_total")
    private BigDecimal lineTotal;

    @Column(name = "currency", nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "price_source", length = 64)
    private String priceSource;

    @Column(name = "price_version", length = 64)
    private String priceVersion;

    @Column(name = "rounding_mode", length = 16)
    private String roundingMode;

    @Column(name = "quote_line_id", length = 64)
    private String quoteLineId;

    @Column(name = "checkout_line_id", length = 64)
    private String checkoutLineId;

    @Column(name = "master_line_id", length = 64)
    private String masterLineId;

    @Column(name = "breakdown_json", columnDefinition = "TEXT")
    private String breakdownJson;
}
