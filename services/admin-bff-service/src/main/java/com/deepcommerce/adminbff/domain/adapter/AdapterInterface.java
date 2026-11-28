package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Adapter interface contract — represents a single callable endpoint exposed by an adapter.
 */
@Data
@Entity
@Table(name = "adapter_interfaces")
public class AdapterInterface {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "interface_code", nullable = false, length = 64)
    private String interfaceCode;

    @Column(name = "interface_name", length = 128)
    private String interfaceName;

    @Column(name = "http_method", length = 16)
    private String httpMethod;

    @Column(name = "path", length = 256)
    private String path;

    @Column(name = "description", length = 512)
    private String description;

    @Column(name = "status", length = 32)
    private String status;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
