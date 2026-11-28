package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "stores")
public class Store {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "boutique_code", nullable = false, length = 64, unique = true)
    private String boutiqueCode;

    @Column(name = "sem_code", length = 64)
    private String semCode;

    @Column(name = "crm_code", length = 64)
    private String crmCode;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(length = 16)
    private String country;

    @Column(length = 128)
    private String city;

    @Column(length = 512)
    private String address;

    @Column(nullable = false)
    private boolean pickup = false;

    @Column(nullable = false)
    private boolean bsaod = false;

    @Column(length = 256)
    private String services;

    @Column(length = 256)
    private String assortments;

    @Column(name = "geo_lat")
    private Double geoLat;

    @Column(name = "geo_lng")
    private Double geoLng;

    @Column(name = "lead_time")
    private Integer leadTime;

    @Column(nullable = false)
    private boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
