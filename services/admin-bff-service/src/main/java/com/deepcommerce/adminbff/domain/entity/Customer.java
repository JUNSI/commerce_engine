package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "customers")
public class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_no", nullable = false, length = 64, unique = true)
    private String customerNo;

    @Column(nullable = false, length = 128)
    private String name;

    @Convert(converter = com.deepcommerce.adminbff.infrastructure.mask.EncryptedStringConverter.class)
    @Column(length = 512)
    private String phone;

    @Convert(converter = com.deepcommerce.adminbff.infrastructure.mask.EncryptedStringConverter.class)
    @Column(length = 512)
    private String email;

    @Column(length = 32)
    private String tier;

    @Column(length = 32)
    private String status;

    @Column(name = "store_code", length = 32)
    private String storeCode;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
