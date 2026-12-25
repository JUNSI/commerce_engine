package com.deepcommerce.apps.management.notification;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Channel/recipient notification consent preference. Absence means default allow;
 * an explicit optedIn=false row blocks provider delivery.
 */
@Entity
@Table(name = "notification_preferences", uniqueConstraints = {
    @UniqueConstraint(name = "uk_notification_pref", columnNames = {"tenant_id", "channel", "recipient"})
})
@Data
public class NotificationPreference {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(nullable = false, length = 256)
    private String recipient;

    @Column(name = "opted_in", nullable = false)
    private Boolean optedIn = Boolean.TRUE;

    @Column(length = 256)
    private String reason;

    @Column(name = "updated_by", length = 128)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
