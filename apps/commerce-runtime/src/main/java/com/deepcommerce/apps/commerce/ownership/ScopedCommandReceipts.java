package com.deepcommerce.apps.commerce.ownership;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Receipt for scoped commands executed against orders.
 */
@Entity
@Table(name = "scoped_command_receipts")
@Data
public class ScopedCommandReceipts {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "command_id", nullable = false, length = 64)
    private String commandId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "command_type", nullable = false, length = 64)
    private String commandType;

    @Column(name = "operator_id", length = 64)
    private String operatorId;

    @Column(name = "result", length = 16)
    private String result;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
