package com.deepcommerce.customer.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.Instant;

@Data
@Entity
@Table(name = "social_bindings", indexes = {
    @Index(name = "idx_bind_customer", columnList = "customer_id"),
    @Index(name = "idx_bind_external", columnList = "external_id")
})
@EqualsAndHashCode(callSuper = true)
public class SocialBinding extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Customer customer;

    @Column(name = "channel", length = 32)
    private String channel;

    @Column(name = "external_id", length = 128)
    private String externalId;

    @Column(name = "bound_at")
    private Instant boundAt;
}
