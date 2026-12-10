package com.deepcommerce.admindomain.domain.workitem;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "work_items")
public class WorkItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "work_id", nullable = false, length = 64, unique = true)
    private String workId;

    @Column(name = "resource_type", nullable = false, length = 32)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, length = 64)
    private String resourceId;

    @Column(name = "action_type", nullable = false, length = 32)
    private String actionType;

    @Column(name = "sla_deadline")
    private LocalDateTime slaDeadline;

    @Column(nullable = false, length = 8)
    private String priority;

    @Column(length = 64)
    private String assignee;

    @Column(name = "lock_holder", length = 64)
    private String lockHolder;

    @Column(name = "lock_expired_at")
    private LocalDateTime lockExpiredAt;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "required_roles", length = 256)
    private String requiredRoles;

    @Column(nullable = false, length = 256)
    private String title;

    @Column(length = 512)
    private String description;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
