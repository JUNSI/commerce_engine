package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "connector_instances")
@Data
public class ConnectorInstance {
    @Id
    @Column(length = 96)
    private String id;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(nullable = false, length = 32)
    private String environment;

    @Column(length = 512)
    private String endpoint;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 64)
    private String version;

    private Boolean simulated = true;

    @Column(name = "last_operation_action", length = 64)
    private String lastOperationAction;

    @Column(name = "last_operation_at")
    private LocalDateTime lastOperationAt;

    @Column(name = "last_operation_success")
    private Boolean lastOperationSuccess;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
