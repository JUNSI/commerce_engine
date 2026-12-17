package com.deepcommerce.inventory.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "stock")
@EqualsAndHashCode(callSuper = true)
public class Stock extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku_id", nullable = false)
    private String skuId;

    @Column(name = "channel_id", nullable = false)
    private String channelId = "DEFAULT";

    @Column(name = "warehouse_code")
    private String warehouseCode;

    @Column(name = "quantity_available", nullable = false)
    private Integer available = 0;

    @Column(name = "quantity_reserved", nullable = false)
    private Integer reserved = 0;

    @Column(name = "confirmed", nullable = false)
    private Integer confirmed = 0;

    // version field removed: already provided by AuditEntity
}
