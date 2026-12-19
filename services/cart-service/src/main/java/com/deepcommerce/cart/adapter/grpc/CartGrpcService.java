package com.deepcommerce.cart.adapter.grpc;

import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.proto.cart.*;
import io.grpc.stub.StreamObserver;
import io.grpc.Context;
import io.grpc.Metadata;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CartGrpcService extends CartServiceGrpc.CartServiceImplBase {

    private static final Metadata.Key<String> KEY_TENANT = Metadata.Key.of("x-ce-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> KEY_MAISON = Metadata.Key.of("x-ce-maison-id", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> KEY_CUSTOMER = Metadata.Key.of("x-ce-customer-id", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> KEY_MARKET = Metadata.Key.of("x-ce-market-id", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> KEY_SELLING_ENTITY = Metadata.Key.of("x-ce-selling-entity-id", Metadata.ASCII_STRING_MARSHALLER);

    private final CartService cartService;

    /**
     * Extracts caller scope from gRPC metadata. The caller must supply its own
     * authenticated scope; we do NOT derive scope from the target cart.
     */
    private String[] resolveCallerScope() {
        Metadata metadata = GrpcMetadataInterceptor.METADATA_KEY.get(Context.current());
        if (metadata == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Missing gRPC metadata");
        }
        String tenant = metadata.get(KEY_TENANT);
        String maison = metadata.get(KEY_MAISON);
        String customer = metadata.get(KEY_CUSTOMER);
        if (tenant == null || tenant.isBlank() || maison == null || maison.isBlank() || customer == null || customer.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Caller scope (tenant, maison, customer) is required in gRPC metadata");
        }
        return new String[]{
            tenant,
            maison,
            customer,
            metadata.get(KEY_MARKET),
            metadata.get(KEY_SELLING_ENTITY)
        };
    }

    @Override
    public void createCart(CreateCartRequest request,
                           StreamObserver<CartResponse> responseObserver) {
        try {
            Cart cart = cartService.createCart(
                    "OnlineSales",
                    request.getChannel(),
                    "CNY",
                    request.getStoreCode(),
                    request.getCustomerId(),
                    null, null, null, null, null
            );
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create cart", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getCart(GetCartRequest request,
                        StreamObserver<CartResponse> responseObserver) {
        try {
            Cart cart = cartService.findByCartNo(request.getCartId());
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void addItem(AddItemRequest request,
                        StreamObserver<CartResponse> responseObserver) {
        try {
            String[] scope = resolveCallerScope();
            Cart cart = cartService.addItem(
                    request.getCartId(),
                    request.getSkuId(),
                    request.getQty(),
                    request.getLineServices(),
                    scope[0], scope[1], scope[2], scope[3], scope[4]
            );
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to add item to cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void removeItem(RemoveItemRequest request,
                           StreamObserver<CartResponse> responseObserver) {
        try {
            String[] scope = resolveCallerScope();
            Cart cart = cartService.removeItem(request.getCartId(), request.getLineId(),
                scope[0], scope[1], scope[2], scope[3], scope[4]);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to remove item from cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateItemQty(UpdateItemQtyRequest request,
                              StreamObserver<CartResponse> responseObserver) {
        try {
            String[] scope = resolveCallerScope();
            Cart cart = cartService.updateItemQty(
                    request.getCartId(),
                    request.getLineId(),
                    request.getQty(),
                    scope[0], scope[1], scope[2], scope[3], scope[4]
            );
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update item qty in cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createExchange(CreateExchangeRequest request,
                               StreamObserver<CartResponse> responseObserver) {
        try {
            Cart cart = cartService.createCart(
                    "Exchange",
                    "Web",
                    "CNY",
                    null, null, null, null, null, null, null
            );
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create exchange cart", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void checkout(CheckoutRequest request,
                         StreamObserver<CartResponse> responseObserver) {
        try {
            String[] scope = resolveCallerScope();
            Cart cart = cartService.checkout(
                    cartService.findByCartNo(request.getCartId()).getId(),
                    request.getShippingAddress(),
                    request.getBillingAddress(),
                    request.getInvoiceType(),
                    scope[0], scope[1], scope[2], scope[3], scope[4]
            );
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to checkout cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void close(CloseRequest request,
                      StreamObserver<CartResponse> responseObserver) {
        try {
            Cart cart = cartService.closeCart(request.getCartId());
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to close cart {}", request.getCartId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private CartResponse toResponse(Cart cart) {
        CartResponse.Builder builder = CartResponse.newBuilder()
                .setCartId(cart.getCartNo())
                .setStatus(cart.getCartStatus())
                .setChannel(cart.getChannel())
                .setCustomerId(cart.getCustomerId() != null ? cart.getCustomerId() : "")
                .setTotalAmount(cart.getTotalAmount() != null ? cart.getTotalAmount() : "")
                .setCurrency(cart.getCurrency() != null ? cart.getCurrency() : "");
        List<CartItem> items = cart.getItems();
        if (items != null) {
            for (CartItem item : items) {
                builder.addItems(com.deepcommerce.proto.cart.CartItem.newBuilder()
                        .setLineId(item.getLineId() != null ? item.getLineId() : "")
                        .setSkuId(item.getSkuId() != null ? item.getSkuId() : "")
                        .setSkuName(item.getSkuId() != null ? item.getSkuId() : "")
                        .setQty(item.getQty() != null ? item.getQty() : 0)
                        .setPriceAmount(item.getUnitPriceAmount() != null ? item.getUnitPriceAmount() : "")
                        .setCurrency(item.getUnitPriceCurrency() != null ? item.getUnitPriceCurrency() : "")
                        .setLineTotal(item.getUnitPriceAmount() != null && item.getQty() != null
                                ? new java.math.BigDecimal(item.getUnitPriceAmount())
                                    .multiply(java.math.BigDecimal.valueOf(item.getQty())).toPlainString()
                                : "")
                        .build());
            }
        }
        return builder.build();
    }
}
