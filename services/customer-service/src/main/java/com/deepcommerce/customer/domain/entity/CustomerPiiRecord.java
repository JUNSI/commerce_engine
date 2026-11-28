package com.deepcommerce.customer.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Entity
@Table(name = "customer_pii_records")
@Data
@EqualsAndHashCode(callSuper = true)
public class CustomerPiiRecord extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, unique = true)
    private Long customerId;

    @Column(name = "customer_no", nullable = false, length = 32)
    private String customerNo;

    @Column(name = "email_hash", length = 64)
    private String emailHash;

    @Column(name = "email_encrypted", length = 512)
    private String emailEncrypted;

    @Column(name = "mobile_hash", length = 64)
    private String mobileHash;

    @Column(name = "mobile_encrypted", length = 512)
    private String mobileEncrypted;

    @Column(name = "name_encrypted", length = 512)
    private String nameEncrypted;

    @Column(name = "id_card_encrypted", length = 512)
    private String idCardEncrypted;

    @Column(name = "vault_ref", length = 128)
    private String vaultRef;

    @Column(name = "retention_until")
    private LocalDateTime retentionUntil;

    @Column(name = "consent_version", length = 16)
    private String consentVersion;
}
