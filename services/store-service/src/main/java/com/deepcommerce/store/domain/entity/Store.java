package com.deepcommerce.store.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "stores")
@Data
@EqualsAndHashCode(callSuper = true)
public class Store extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String boutiqueCode;
    private String semCode;
    private String crmCode;
    private String name;
    private String country;
    private String city;
    private String address;
    private boolean pickup;
    private boolean bsaod;
    private String services;
    private String assortments;
    private Double geoLat;
    private Double geoLng;
    private Integer leadTime;
    private boolean active;

    @Column(name = "opening_hours", columnDefinition = "TEXT")
    private String openingHours;

    @Column(name = "status", length = 16)
    private String status;
}
