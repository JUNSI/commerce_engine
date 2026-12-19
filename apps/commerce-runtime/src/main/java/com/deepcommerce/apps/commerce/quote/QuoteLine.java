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
}
