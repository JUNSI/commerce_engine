package com.deepcommerce.catalog.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@Entity
@Table(name = "products", indexes = {
    @Index(name = "idx_prod_category", columnList = "category"),
    @Index(name = "idx_prod_brand", columnList = "brand"),
    @Index(name = "idx_prod_status", columnList = "status")
})
@EqualsAndHashCode(callSuper = true)
public class Product extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku", nullable = false, unique = true, length = 64)
    private String sku;

    @Column(name = "name", nullable = false, length = 256)
    private String name;

    @Column(name = "category", length = 64)
    private String category;

    @Column(name = "brand", length = 64)
    private String brand;

    @Column(name = "price", precision = 18, scale = 2)
    private BigDecimal price;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "tags", length = 512)
    private String tags;

    @Column(name = "status", length = 16)
    private String status;

    @Column(name = "spu_id", length = 64)
    private String spuId;

    @Column(name = "attributes", columnDefinition = "TEXT")
    private String attributes;
}
