package com.deepcommerce.catalog.application.service;

import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.catalog.domain.search.ProductSearchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Catalog search with ES-to-DB fallback chain.
 * When Elasticsearch is unhealthy, queries degrade to JPA repository.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogSearchService {

    private final ProductSearchRepository searchRepository;
    private final ProductRepository productRepository;

    /** Volatile flag indicating ES health; updated by sync operations. */
    private final AtomicBoolean esHealthy = new AtomicBoolean(true);

    public List<ProductDocument> searchByName(String name) {
        if (esHealthy.get()) {
            try {
                List<ProductDocument> results = searchRepository.findByNameContaining(name);
                return results;
            } catch (Exception e) {
                log.warn("ES query failed, degrading to DB: searchByName({})", name);
                esHealthy.set(false);
            }
        }
        return degradeToDbByName(name);
    }

    public List<ProductDocument> searchByCategory(String category) {
        if (esHealthy.get()) {
            try {
                return searchRepository.findByCategory(category);
            } catch (Exception e) {
                log.warn("ES query failed, degrading to DB: searchByCategory({})", category);
                esHealthy.set(false);
            }
        }
        return degradeToDbByCategory(category);
    }

    public List<ProductDocument> searchByBrand(String brand) {
        if (esHealthy.get()) {
            try {
                return searchRepository.findByBrand(brand);
            } catch (Exception e) {
                log.warn("ES query failed, degrading to DB: searchByBrand({})", brand);
                esHealthy.set(false);
            }
        }
        return degradeToDbByBrand(brand);
    }

    public void markEsHealthy(boolean healthy) {
        boolean previous = esHealthy.getAndSet(healthy);
        if (previous != healthy) {
            log.info("ES health state changed: {} -> {}", previous, healthy);
        }
    }

    public boolean isEsHealthy() {
        return esHealthy.get();
    }

    private List<ProductDocument> degradeToDbByName(String name) {
        try {
            return productRepository.findByNameContainingIgnoreCase(name).stream()
                    .map(this::toDocument)
                    .toList();
        } catch (Exception e) {
            log.error("DB fallback also failed for name search: {}", name, e);
            return Collections.emptyList();
        }
    }

    private List<ProductDocument> degradeToDbByCategory(String category) {
        try {
            return productRepository.findByCategory(category).stream()
                    .map(this::toDocument)
                    .toList();
        } catch (Exception e) {
            log.error("DB fallback also failed for category search: {}", category, e);
            return Collections.emptyList();
        }
    }

    private List<ProductDocument> degradeToDbByBrand(String brand) {
        try {
            return productRepository.findByBrand(brand).stream()
                    .map(this::toDocument)
                    .toList();
        } catch (Exception e) {
            log.error("DB fallback also failed for brand search: {}", brand, e);
            return Collections.emptyList();
        }
    }

    private ProductDocument toDocument(Product product) {
        ProductDocument doc = new ProductDocument();
        doc.setId(product.getId());
        doc.setSku(product.getSku());
        doc.setName(product.getName());
        doc.setCategory(product.getCategory());
        doc.setBrand(product.getBrand());
        doc.setPrice(product.getPrice());
        doc.setDescription(product.getDescription());
        doc.setTags(product.getTags());
        doc.setStatus(product.getStatus());
        return doc;
    }
}
