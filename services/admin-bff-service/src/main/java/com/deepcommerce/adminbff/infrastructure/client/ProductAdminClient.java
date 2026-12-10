package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.catalog.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ProductAdminClient {

    @GrpcClient("catalog-service")
    private ProductAdminServiceGrpc.ProductAdminServiceBlockingStub productStub;

    public List<Product> listProducts(int page, int size, String status, String category) {
        try {
            ListProductsRequest.Builder builder = ListProductsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (category != null) builder.setCategory(category);
            return productStub.listProducts(builder.build()).getProductsList();
        } catch (Exception e) {
            log.warn("Failed to list products: {}", e.getMessage());
            return List.of();
        }
    }

    public Product getProduct(Long id) {
        try {
            GetProductRequest req = GetProductRequest.newBuilder().setId(id).build();
            return productStub.getProduct(req);
        } catch (Exception e) {
            log.warn("Failed to get product: {}", e.getMessage());
            return null;
        }
    }

    public Product createProduct(CreateProductRequest req) {
        try {
            return productStub.createProduct(req);
        } catch (Exception e) {
            log.warn("Failed to create product: {}", e.getMessage());
            return null;
        }
    }

    public Product updateProduct(UpdateProductRequest req) {
        try {
            return productStub.updateProduct(req);
        } catch (Exception e) {
            log.warn("Failed to update product: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteProduct(Long id) {
        try {
            DeleteProductRequest req = DeleteProductRequest.newBuilder().setId(id).build();
            return productStub.deleteProduct(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete product: {}", e.getMessage());
            return false;
        }
    }
}
