package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "campaigns")
public class Campaign {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64, unique = true)
    private String code;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(length = 32)
    private String type;

    @Column(nullable = false, name = "\"value\"")
    private Integer value;

    @Column(length = 32)
    private String status;

    @Column(name = "start_at", length = 32)
    private String startAt;

    @Column(name = "end_at", length = 32)
    private String endAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
