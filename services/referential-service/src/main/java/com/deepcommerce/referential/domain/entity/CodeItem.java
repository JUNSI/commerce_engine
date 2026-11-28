package com.deepcommerce.referential.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "code_items", indexes = {
        @Index(name = "idx_ci_table_locale", columnList = "tableCode,locale")
})
@Data
@EqualsAndHashCode(callSuper = true)
public class CodeItem extends AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String tableCode;

    @Column(nullable = false, length = 64)
    private String itemCode;

    @Column(nullable = false, length = 256)
    private String itemValue;

    @Column(length = 16)
    private String locale = "zh_CN";

    private Integer sortOrder;

    @Column(length = 64)
    private String parentCode;

    private boolean active = true;
}
