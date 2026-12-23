package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;

@Entity
@Table(name = "quote_lines")
@Data
public class QuoteLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "quote_id", nullable = false)
    private Long quoteId;

    @Column(name = "line_id", nullable = false, length = 64)
    private String lineId;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(name = "product_name", length = 256)
    private String productName;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", nullable = false, precision = 18, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "line_total", nullable = false, precision = 18, scale = 2)
    private BigDecimal lineTotal;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(name = "price_source", length = 64)
    private String priceSource;

    @Column(name = "price_version", length = 64)
    private String priceVersion;

    @Column(name = "rounding_mode", length = 16)
    private String roundingMode;

    @Column(name = "checkout_line_id", length = 64)
    private String checkoutLineId;

    @Column(name = "master_line_id", length = 64)
    private String masterLineId;

    @Column(name = "breakdown_json", columnDefinition = "TEXT")
    private String breakdownJson;

    @Column(name = "customization_json", columnDefinition = "TEXT")
    private String customizationJson;
}
