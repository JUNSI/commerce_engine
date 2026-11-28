package com.deepcommerce.referential.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@Entity
@Table(name = "code_tables")
@Data
@EqualsAndHashCode(callSuper = true)
public class CodeTable extends AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String tableCode;

    @Column(nullable = false, length = 128)
    private String description;

    @Column(length = 16)
    private String scope; // GLOBAL / TENANT / CHANNEL

    @Column(length = 64)
    private String tenantId;

    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;

    private boolean active = true;
}
