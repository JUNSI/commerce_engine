package com.deepcommerce.notification.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "notification_templates")
@Data
@EqualsAndHashCode(callSuper = true)
public class NotificationTemplate extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String templateCode;
    private String name;
    private String channel;
    private String subject;
    private String content;
    private boolean active;
}
