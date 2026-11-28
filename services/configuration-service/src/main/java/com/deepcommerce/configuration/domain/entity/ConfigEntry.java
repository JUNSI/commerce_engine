package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "config_entries")
@Data
@EqualsAndHashCode(callSuper = true)
public class ConfigEntry extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String configKey;
    private String configValue;
    private String scope;
    private String description;
    private Long version;
}
