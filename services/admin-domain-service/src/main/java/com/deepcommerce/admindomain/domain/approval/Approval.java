package com.deepcommerce.admindomain.domain.approval;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "approvals")
public class Approval {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "approval_no", nullable = false, length = 64, unique = true)
    private String approvalNo;

    @Column(nullable = false, length = 32)
    private String type;

    @Column(name = "target_type", nullable = false, length = 32)
    private String targetType;

    @Column(name = "target_no", nullable = false, length = 64)
    private String targetNo;

    @Column(nullable = false, length = 64)
    private String requester;

    @Column(length = 64)
    private String approver;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "requested_at")
    private LocalDateTime requestedAt;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(length = 512)
    private String comment;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
