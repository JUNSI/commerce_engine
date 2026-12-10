package com.deepcommerce.catalog.adapter.grpc;

import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.proto.catalog.CreateProductRequest;
import com.deepcommerce.proto.catalog.DeleteProductRequest;
import com.deepcommerce.proto.catalog.DeleteProductResponse;
import com.deepcommerce.proto.catalog.GetProductRequest;
import com.deepcommerce.proto.catalog.ListProductsRequest;
import com.deepcommerce.proto.catalog.ListProductsResponse;
import com.deepcommerce.proto.catalog.ProductAdminServiceGrpc;
import com.deepcommerce.proto.catalog.UpdateProductRequest;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ProductAdminGrpcService extends ProductAdminServiceGrpc.ProductAdminServiceImplBase {

    private final ProductRepository productRepository;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_INSTANT;

    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<ListProductsResponse> responseObserver) {
        try {
            Pageable pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<Product> page;
            if (!request.getCategory().isEmpty() || !request.getStatus().isEmpty()) {
                List<Product> filtered = productRepository.findAll().stream()
                        .filter(p -> request.getCategory().isEmpty() || request.getCategory().equals(p.getCategory()))
                        .filter(p -> request.getStatus().isEmpty() || request.getStatus().equals(p.getStatus()))
                        .toList();
                page = toPage(filtered, pr);
            } else {
                page = productRepository.findAll(pr);
            }
            ListProductsResponse.Builder builder = ListProductsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(p -> builder.addProducts(toProto(p)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list products", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<com.deepcommerce.proto.catalog.Product> responseObserver) {
        try {
            Product product = productRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Product not found: " + request.getId()));
            responseObserver.onNext(toProto(product));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get product", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createProduct(CreateProductRequest request, StreamObserver<com.deepcommerce.proto.catalog.Product> responseObserver) {
        try {
            Product product = new Product();
            product.setSku(request.getSku());
            product.setName(request.getName());
            product.setCategory(request.getCategory());
            product.setPrice(BigDecimal.valueOf(request.getPrice()).movePointLeft(2));
            product.setStatus(request.getStatus());
            Product saved = productRepository.save(product);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create product", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateProduct(UpdateProductRequest request, StreamObserver<com.deepcommerce.proto.catalog.Product> responseObserver) {
        try {
            Product product = productRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Product not found: " + request.getId()));
            if (!request.getSku().isEmpty()) product.setSku(request.getSku());
            if (!request.getName().isEmpty()) product.setName(request.getName());
            if (!request.getCategory().isEmpty()) product.setCategory(request.getCategory());
            product.setPrice(BigDecimal.valueOf(request.getPrice()).movePointLeft(2));
            if (!request.getStatus().isEmpty()) product.setStatus(request.getStatus());
            Product saved = productRepository.save(product);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update product", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteProduct(DeleteProductRequest request, StreamObserver<DeleteProductResponse> responseObserver) {
        try {
            productRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteProductResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete product", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.catalog.Product toProto(Product product) {
        com.deepcommerce.proto.catalog.Product.Builder builder = com.deepcommerce.proto.catalog.Product.newBuilder()
                .setId(product.getId())
                .setSku(product.getSku() == null ? "" : product.getSku())
                .setName(product.getName() == null ? "" : product.getName())
                .setCategory(product.getCategory() == null ? "" : product.getCategory())
                .setStatus(product.getStatus() == null ? "" : product.getStatus());
        if (product.getPrice() != null) {
            builder.setPrice(product.getPrice().setScale(2, RoundingMode.HALF_UP).movePointRight(2).intValue());
        }
        if (product.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(product.getCreatedAt()));
        }
        if (product.getUpdatedAt() != null) {
            builder.setUpdatedAt(DTF.format(product.getUpdatedAt()));
        }
        return builder.build();
    }

    private <T> Page<T> toPage(List<T> list, Pageable pageable) {
        int total = list.size();
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), total);
        List<T> content = start >= total ? List.of() : list.subList(start, end);
        return new PageImpl<>(content, pageable, total);
    }
}
