package com.deepcommerce.inventory.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "back_in_stock_registrations")
@EqualsAndHashCode(callSuper = true)
public class BackInStockRegistration extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "customer_external_id", length = 64)
    private String customerExternalId;

    @Column(name = "email", length = 128)
    private String email;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "channel", length = 32)
    private String channel;
}
