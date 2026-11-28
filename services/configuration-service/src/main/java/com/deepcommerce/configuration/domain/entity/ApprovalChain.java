package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "approval_chains")
@Data
@EqualsAndHashCode(callSuper = true)
public class ApprovalChain extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chain_code", nullable = false, unique = true, length = 32)
    private String chainCode;

    @Column(name = "chain_name", nullable = false, length = 128)
    private String chainName;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "config_yaml", nullable = false, columnDefinition = "TEXT")
    private String configYaml;

    @Column(nullable = false)
    private Boolean enabled = true;
}
