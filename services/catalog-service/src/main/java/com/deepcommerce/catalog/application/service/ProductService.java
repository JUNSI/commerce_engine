package com.deepcommerce.catalog.application.service;

import com.deepcommerce.catalog.adapter.amqp.CatalogEventPublisher;
import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.catalog.domain.search.ProductSearchRepository;
import com.deepcommerce.catalog.infrastructure.event.ProductEventListener;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {
    private final ProductRepository productRepository;
    private final ProductSearchRepository searchRepository;
    private final ProductEventListener eventListener;
    private final CatalogEventPublisher eventPublisher;
    private final CatalogSearchService searchService;

    public Product findById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Product not found: " + id));
    }

    @Transactional
    public Product createProduct(String sku, String name, String category, String brand,
                                  BigDecimal price, String description, String tags,
                                  String spuId, String attributes) {
        Product product = new Product();
        product.setSku(sku);
        product.setName(name);
        product.setCategory(category);
        product.setBrand(brand);
        product.setPrice(price);
        product.setDescription(description);
        product.setTags(tags);
        product.setSpuId(spuId);
        product.setAttributes(attributes);
        product.setStatus("ACTIVE");
        Product saved = productRepository.save(product);
        eventPublisher.publishProductCreated(saved.getSku(), saved.getName(), saved.getCategory(), saved.getPrice());
        eventListener.syncToElasticsearch(saved);
        return saved;
    }

    @Transactional
    public Product updateProduct(Long id, String name, String category, String brand,
                                  BigDecimal price, String description, String tags,
                                  String status, String spuId, String attributes) {
        Product product = findById(id);
        if (name != null) product.setName(name);
        if (category != null) product.setCategory(category);
        if (brand != null) product.setBrand(brand);
        if (price != null) product.setPrice(price);
        if (description != null) product.setDescription(description);
        if (tags != null) product.setTags(tags);
        if (status != null) product.setStatus(status);
        if (spuId != null) product.setSpuId(spuId);
        if (attributes != null) product.setAttributes(attributes);
        Product saved = productRepository.save(product);
        eventPublisher.publishProductUpdated(saved.getSku(), saved.getName(), saved.getStatus());
        eventListener.syncToElasticsearch(saved);
        return saved;
    }

    @Transactional
    public void deleteProduct(Long id) {
        Product product = findById(id);
        productRepository.deleteById(id);
        eventPublisher.publishProductDeleted(product.getSku(), id);
        eventListener.deleteFromElasticsearch(id);
        eventListener.deleteFromMongoDB(id);
    }

    public List<ProductDocument> searchByName(String name) {
        return searchService.searchByName(name);
    }

    public List<ProductDocument> searchByCategory(String category) {
        return searchService.searchByCategory(category);
    }

    public List<ProductDocument> searchByBrand(String brand) {
        return searchService.searchByBrand(brand);
    }

    public List<Product> findBySpuId(String spuId) {
        return productRepository.findBySpuId(spuId);
    }

    public List<Product> findAll() {
        return productRepository.findAll();
    }
}
