package com.deepcommerce.address.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@Entity
@Table(name = "addresss")
@EqualsAndHashCode(callSuper = true)
public class Address extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "address_no", nullable = false, unique = true, length = 32)
    private String addressNo;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(nullable = false, length = 16)
    private String type = "SHIPPING";

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = false;

    @Column(name = "recipient_name", nullable = false, length = 64)
    private String recipientName;

    @Column(nullable = false, length = 32)
    private String phone;

    @Column(name = "country_code", nullable = false, length = 4)
    private String countryCode = "CN";

    @Column(nullable = false, length = 64)
    private String province;

    @Column(nullable = false, length = 64)
    private String city;

    @Column(length = 64)
    private String district;

    @Column(nullable = false, length = 128)
    private String street;

    @Column(nullable = false, length = 256)
    private String detail;

    @Column(name = "postal_code", length = 16)
    private String postalCode;

    @Column(precision = 10, scale = 8)
    private BigDecimal latitude;

    @Column(precision = 11, scale = 8)
    private BigDecimal longitude;

    @Column(length = 16)
    private String label;

    @Column(nullable = false)
    private Boolean verified = false;

    @Column(name = "verification_source", length = 32)
    private String verificationSource;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
