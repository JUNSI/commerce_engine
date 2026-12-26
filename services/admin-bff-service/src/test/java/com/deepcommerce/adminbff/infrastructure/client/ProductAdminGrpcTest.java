package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.catalog.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class ProductAdminGrpcTest extends AdminGrpcContract<ProductAdminClient> {
    ProductAdminGrpcTest() {
        super(new ProductAdminClient(), ProductAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listProducts() throws IOException {
        var request = ListProductsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setCategory("category-31").build();
        var first = Product.newBuilder().setId(431L).build();
        var second = Product.newBuilder().setId(207L).build();
        var reply = ListProductsResponse.newBuilder()
                .addProducts(first).addProducts(second).build();
        check(ProductAdminServiceGrpc.getListProductsMethod(), request, reply,
                () -> client.listProducts(3, 17, "OPEN", "category-31"),
                List.of(first, second), List.of());
    }

    @Test
    void getProduct() throws IOException {
        var request = GetProductRequest.newBuilder().setId(431L).build();
        var reply = Product.newBuilder().setId(431L).build();
        check(ProductAdminServiceGrpc.getGetProductMethod(), request, reply,
                () -> client.getProduct(431L),
                reply, null);
    }

    @Test
    void createProduct() throws IOException {
        var request = CreateProductRequest.newBuilder().setSku("SKU-19").setName("name-31")
                .setCategory("category-31").setPrice(1890).build();
        var reply = Product.newBuilder().setId(431L).build();
        check(ProductAdminServiceGrpc.getCreateProductMethod(), request, reply,
                () -> client.createProduct(request),
                reply, null);
    }

    @Test
    void updateProduct() throws IOException {
        var request = UpdateProductRequest.newBuilder().setId(431L).setSku("SKU-19").setName("name-31")
                .setCategory("category-31").build();
        var reply = Product.newBuilder().setId(431L).build();
        check(ProductAdminServiceGrpc.getUpdateProductMethod(), request, reply,
                () -> client.updateProduct(request),
                reply, null);
    }

    @Test
    void deleteProduct() throws IOException {
        var request = DeleteProductRequest.newBuilder().setId(431L).build();
        var reply = DeleteProductResponse.newBuilder().setSuccess(true).build();
        check(ProductAdminServiceGrpc.getDeleteProductMethod(), request, reply,
                () -> client.deleteProduct(431L),
                true, false);
    }
}
