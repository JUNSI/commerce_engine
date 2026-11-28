package com.deepcommerce.catalog.infrastructure.event;

import com.deepcommerce.catalog.application.service.CatalogSearchService;
import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.mongo.ProductMongoDocument;
import com.deepcommerce.catalog.domain.mongo.ProductMongoRepository;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.catalog.domain.search.ProductSearchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProductEventListener {
    private final ProductSearchRepository searchRepository;
    private final ProductMongoRepository mongoRepository;
    private final CatalogSearchService searchService;

    @TransactionalEventListener
    public void onProductSaved(Product product) {
        syncToElasticsearch(product);
        syncToMongoDB(product);
    }

    public void syncToElasticsearch(Product product) {
        try {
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
            searchRepository.save(doc);
            log.debug("Synced product {} to ES", product.getSku());
            searchService.markEsHealthy(true);
        } catch (Exception e) {
            log.error("Failed to sync product {} to ES", product.getSku(), e);
            searchService.markEsHealthy(false);
        }
    }

    public void syncToMongoDB(Product product) {
        try {
            ProductMongoDocument doc = mongoRepository.findByProductId(product.getId()).orElse(new ProductMongoDocument());
            doc.setProductId(product.getId());
            doc.setSku(product.getSku());
            doc.setName(product.getName());
            doc.setCategory(product.getCategory());
            doc.setBrand(product.getBrand());
            doc.setPrice(product.getPrice());
            doc.setDescription(product.getDescription());
            doc.setTags(product.getTags());
            doc.setStatus(product.getStatus());
            doc.setSpuId(product.getSpuId());
            doc.setAttributes(product.getAttributes());
            doc.setSyncedAt(LocalDateTime.now());
            mongoRepository.save(doc);
            log.debug("Synced product {} to MongoDB", product.getSku());
        } catch (Exception e) {
            log.error("Failed to sync product {} to MongoDB", product.getSku(), e);
        }
    }

    public void deleteFromElasticsearch(Long productId) {
        try {
            searchRepository.deleteById(productId);
            log.debug("Deleted product {} from ES", productId);
        } catch (Exception e) {
            log.error("Failed to delete product {} from ES", productId, e);
        }
    }

    public void deleteFromMongoDB(Long productId) {
        try {
            mongoRepository.deleteByProductId(productId);
            log.debug("Deleted product {} from MongoDB", productId);
        } catch (Exception e) {
            log.error("Failed to delete product {} from MongoDB", productId, e);
        }
    }
}
