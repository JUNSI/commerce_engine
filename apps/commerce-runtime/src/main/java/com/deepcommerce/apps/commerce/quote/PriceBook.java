package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "price_book")
@Data
public class PriceBook {
    @Id
    @Column(length = 64)
    private String sku;

    @Column(name = "product_name", nullable = false, length = 256)
    private String productName;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(name = "unit_price", nullable = false, precision = 18, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, length = 64)
    private String source;

    @Column(name = "price_version", length = 64)
    private String priceVersion = "v1";

    private Boolean active = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
