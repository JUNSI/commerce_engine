package com.deepcommerce.inventory.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "reservations", indexes = {
    @Index(name = "idx_res_sku", columnList = "sku"),
    @Index(name = "idx_res_status", columnList = "status")
})
@EqualsAndHashCode(callSuper = true)
public class Reservation extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_no", nullable = false, unique = true, length = 32)
    private String reservationNo;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "source", length = 32)
    private String source;

    @Column(name = "order_id", length = 64)
    private String orderId;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    @Column(name = "expire_at")
    private LocalDateTime expireAt;

    @Column(name = "reason", length = 256)
    private String reason;
}
