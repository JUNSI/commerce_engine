package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "connectors")
@Data
public class Connector {
    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(nullable = false, length = 32)
    private String type;

    @Column(length = 64)
    private String version;

    @Column(nullable = false, length = 24)
    private String status;

    private Boolean simulated = true;

    @Column(length = 64)
    private String owner = "INTEGRATION";

    @Column(length = 512)
    private String description;

    @Column(name = "last_operation_action", length = 64)
    private String lastOperationAction;

    @Column(name = "last_operation_at")
    private LocalDateTime lastOperationAt;

    @Column(name = "last_operation_success")
    private Boolean lastOperationSuccess;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
