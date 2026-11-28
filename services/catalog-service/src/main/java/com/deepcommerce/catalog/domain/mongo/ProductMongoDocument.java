package com.deepcommerce.catalog.domain.mongo;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Document(collection = "products")
public class ProductMongoDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    private Long productId;

    @Indexed(unique = true)
    private String sku;

    private String name;
    private String category;
    private String brand;
    private BigDecimal price;
    private String description;
    private String tags;
    private String status;
    private String spuId;
    private String attributes;

    private LocalDateTime syncedAt;
}
