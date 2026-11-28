package com.deepcommerce.referential.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "referential_entries")
@Data
@EqualsAndHashCode(callSuper = true)
public class ReferentialEntry extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String category;
    private String code;
    private String value;
    private String locale;
    private Integer sortOrder;
    private boolean active;
}
