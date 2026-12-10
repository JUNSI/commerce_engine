package com.deepcommerce.customer.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.Instant;

@Data
@Entity
@Table(name = "customer_consents", indexes = {
    @Index(name = "idx_cons_customer", columnList = "customer_id"),
    @Index(name = "idx_cons_type", columnList = "type")
})
@EqualsAndHashCode(callSuper = true)
public class CustomerConsent extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Customer customer;

    @Column(name = "type", length = 32)
    private String type;

    @Column(name = "granted")
    private Boolean granted;

    @Column(name = "channel", length = 32)
    private String channel;

    @Column(name = "granted_at")
    private Instant grantedAt;
}
