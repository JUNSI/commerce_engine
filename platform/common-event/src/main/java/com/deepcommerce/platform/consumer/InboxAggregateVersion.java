package com.deepcommerce.platform.consumer;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Data
@Entity
@Table(name = "inbox_aggregate_versions",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_inbox_aggregate_version",
        columnNames = {"tenant_id", "consumer_name", "aggregate_source", "aggregate_id"}
    ),
    indexes = {
        @Index(name = "idx_inbox_aggregate_consumer", columnList = "tenantId,consumerName")
    }
)
public class InboxAggregateVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "consumer_name", nullable = false, length = 128)
    private String consumerName;

    @Column(name = "aggregate_source", nullable = false, length = 128)
    private String aggregateSource;

    @Column(name = "aggregate_id", nullable = false, length = 128)
    private String aggregateId;

    @Column(name = "last_version", nullable = false)
    private Long lastVersion = 0L;

    @Column(name = "last_event_id", length = 64)
    private String lastEventId;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
