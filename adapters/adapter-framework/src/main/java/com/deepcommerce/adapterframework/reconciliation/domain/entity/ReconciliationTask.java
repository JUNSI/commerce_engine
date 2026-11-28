package com.deepcommerce.adapterframework.reconciliation.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

@Entity
@Table(name = "reconciliation_tasks")
@Data
@EqualsAndHashCode(callSuper = true)
public class ReconciliationTask extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_code", nullable = false, unique = true, length = 64)
    private String taskCode;

    @Column(name = "adapter_type", length = 32)
    private String adapterType;

    @Column(name = "vendor", length = 64)
    private String vendor;

    @Column(name = "biz_date")
    private LocalDate bizDate;

    @Column(name = "status", length = 16)
    private String status;

    @Column(name = "total_records")
    private Integer totalRecords;

    @Column(name = "matched_records")
    private Integer matchedRecords;

    @Column(name = "discrepancy_count")
    private Integer discrepancyCount;

    @Column(name = "result_summary", columnDefinition = "TEXT")
    private String resultSummary;
}
