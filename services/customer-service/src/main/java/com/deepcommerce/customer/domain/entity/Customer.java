package com.deepcommerce.customer.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(name = "customers", indexes = {
    @Index(name = "idx_cust_email", columnList = "email"),
    @Index(name = "idx_cust_mobile", columnList = "mobile"),
    @Index(name = "idx_cust_tier", columnList = "tier")
})
@EqualsAndHashCode(callSuper = true)
public class Customer extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_no", nullable = false, unique = true, length = 32)
    private String customerNo;

    @Column(name = "email", length = 128)
    private String email;

    @Column(name = "email_encrypted", length = 256)
    private String emailEncrypted;

    @Column(name = "email_hash", length = 64)
    private String emailHash;

    @Column(name = "mobile", length = 32)
    private String mobile;

    @Column(name = "mobile_encrypted", length = 256)
    private String mobileEncrypted;

    @Column(name = "phone_enc", length = 512)
    private String phoneEnc;

    @Column(name = "phone_hash", length = 64, unique = true)
    private String phoneHash;

    @Column(name = "password_hash", length = 256)
    private String passwordHash;

    @Column(name = "name", length = 128)
    private String name;

    @Column(name = "name_enc", length = 512)
    private String nameEnc;

    @Column(name = "name_pinyin", length = 256)
    private String namePinyin;

    @Column(name = "tier", length = 16)
    private String tier;

    @Column(name = "tags", length = 512)
    private String tags;

    @Column(name = "gender", length = 16)
    private String gender;

    @Column(name = "preferred_language", length = 16)
    private String preferredLanguage;

    @Column(name = "status", length = 16)
    private String status;

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CustomerAddress> addresses = new ArrayList<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CustomerConsent> consents = new ArrayList<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<SocialBinding> socialBindings = new ArrayList<>();
}
