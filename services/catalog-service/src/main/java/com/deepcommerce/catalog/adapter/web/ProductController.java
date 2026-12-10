package com.deepcommerce.catalog.adapter.web;

import com.deepcommerce.catalog.application.service.ProductService;
import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductController {
    private final ProductService service;

    @PostMapping
    public Result<Product> create(@RequestBody Map<String, Object> request) {
        Product product = service.createProduct(
                (String) request.get("sku"),
                (String) request.get("name"),
                (String) request.get("category"),
                (String) request.get("brand"),
                request.get("price") != null ? new BigDecimal(request.get("price").toString()) : null,
                (String) request.get("description"),
                (String) request.get("tags"),
                (String) request.get("spuId"),
                (String) request.get("attributes"));
        return Result.ok(product, TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<Product> get(@PathVariable Long id) {
        Product product = service.findById(id);
        return Result.ok(product, TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Product> update(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Product product = service.updateProduct(
                id,
                (String) request.get("name"),
                (String) request.get("category"),
                (String) request.get("brand"),
                request.get("price") != null ? new BigDecimal(request.get("price").toString()) : null,
                (String) request.get("description"),
                (String) request.get("tags"),
                (String) request.get("status"),
                (String) request.get("spuId"),
                (String) request.get("attributes"));
        return Result.ok(product, TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.deleteProduct(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<List<Product>> list() {
        return Result.ok(service.findAll(), TraceContext.getOrCreate());
    }

    @GetMapping("/search")
    public Result<List<ProductDocument>> search(
            @RequestParam(name = "name", required = false) String name,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "brand", required = false) String brand) {
        List<ProductDocument> results;
        if (name != null) {
            results = service.searchByName(name);
        } else if (category != null) {
            results = service.searchByCategory(category);
        } else if (brand != null) {
            results = service.searchByBrand(brand);
        } else {
            results = List.of();
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    @GetMapping("/by-spu/{spuId}")
    public Result<List<Product>> bySpu(@PathVariable String spuId) {
        return Result.ok(service.findBySpuId(spuId), TraceContext.getOrCreate());
    }
}
