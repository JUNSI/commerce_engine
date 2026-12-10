package com.deepcommerce.customer.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "customer_addresses", indexes = {
    @Index(name = "idx_addr_customer", columnList = "customer_id")
})
@EqualsAndHashCode(callSuper = true)
public class CustomerAddress extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Customer customer;

    @Column(name = "label", length = 32)
    private String label;

    @Column(name = "name", length = 128)
    private String name;

    @Column(name = "phone", length = 32)
    private String phone;

    @Column(name = "local_first_name", length = 64)
    private String localFirstName;

    @Column(name = "local_last_name", length = 64)
    private String localLastName;

    @Column(name = "district", length = 64)
    private String district;

    @Column(name = "region_code", length = 16)
    private String regionCode;

    @Column(name = "city", length = 64)
    private String city;

    @Column(name = "detail", length = 256)
    private String detail;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "boutique_code", length = 32)
    private String boutiqueCode;

    @Column(name = "pickup_location_ref", length = 64)
    private String pickupLocationRef;

    @Column(name = "is_default")
    private Boolean isDefault;
}
