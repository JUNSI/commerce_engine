package com.deepcommerce.catalog.domain.mongo;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ProductMongoRepository extends MongoRepository<ProductMongoDocument, String> {
    Optional<ProductMongoDocument> findByProductId(Long productId);
    Optional<ProductMongoDocument> findBySku(String sku);
    void deleteByProductId(Long productId);
}
