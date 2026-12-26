package com.deepcommerce.adminbff.domain.reconciliation;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "dead_letter_operations", indexes = {
    @Index(name = "idx_dlq_op_event", columnList = "event_id,created_at")
})
public class DeadLetterOperation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(nullable = false, length = 24)
    private String action;

    @Column(length = 128)
    private String operator;

    @Column(length = 512)
    private String note;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
