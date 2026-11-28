package com.deepcommerce.catalog.domain.search;

import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductSearchRepository extends ElasticsearchRepository<ProductDocument, Long> {
    List<ProductDocument> findByNameContaining(String name);
    List<ProductDocument> findByCategory(String category);
    List<ProductDocument> findByBrand(String brand);
    List<ProductDocument> findByStatus(String status);
}
