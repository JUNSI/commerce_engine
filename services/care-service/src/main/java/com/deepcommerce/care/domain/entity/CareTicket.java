package com.deepcommerce.care.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "care_tickets")
@Data
@EqualsAndHashCode(callSuper = true)
public class CareTicket extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String ticketNo;
    private String orderNo;
    private String customerId;
    private String type;
    private String status;
    private String priority;
    private String subject;
    private String description;
    private String assignedTo;
    private String evidenceUrls;
    private String returnReason;
    private String refundStatus;

    @Column(name = "sync_state")
    private String syncState;

    @Column(name = "sync_diffs", columnDefinition = "json")
    private String syncDiffs;
}
