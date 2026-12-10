package com.deepcommerce.care.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "care_ticket_comments")
@Data
@EqualsAndHashCode(callSuper = true)
public class CareTicketComment extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_id", nullable = false)
    private Long ticketId;

    @Column(name = "author", length = 64)
    private String author;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;
}
