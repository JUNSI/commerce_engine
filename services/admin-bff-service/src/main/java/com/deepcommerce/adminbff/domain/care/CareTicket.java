package com.deepcommerce.adminbff.domain.care;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "care_tickets")
public class CareTicket {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_no", nullable = false, length = 32, unique = true)
    private String ticketNo;

    @Column(name = "order_no", length = 32)
    private String orderNo;

    @Column(name = "customer_id", length = 32)
    private String customerId;

    @Column(length = 16)
    private String type;

    @Column(length = 16)
    private String status;

    @Column(length = 8)
    private String priority;

    @Column(length = 128)
    private String subject;

    @Column(length = 1024)
    private String description;

    @Column(name = "assigned_to", length = 64)
    private String assignedTo;

    @Column(name = "evidence_urls", length = 1024)
    private String evidenceUrls;

    @Column(name = "return_reason", length = 256)
    private String returnReason;

    @Column(name = "refund_status", length = 16)
    private String refundStatus;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
