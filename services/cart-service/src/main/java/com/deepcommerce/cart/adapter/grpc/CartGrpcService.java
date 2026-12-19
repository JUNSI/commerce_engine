package com.deepcommerce.cart.adapter.grpc;

import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.proto.cart.*;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CartGrpcService extends CartServiceGrpc.CartServiceImplBase {

    private final CartService cartService;

    private CartOwnershipService.CartScope callerScope(String bodyCustomerId) {
        Metadata metadata = GrpcMetadataInterceptor.METADATA_KEY.get();
        if (metadata == null) {
            throw Status.PERMISSION_DENIED.withDescription("Missing gRPC ownership metadata").asRuntimeException();
        }
        Metadata.Key<String> tenant = Metadata.Key.of("x-ce-tenant-id", Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> maison = Metadata.Key.of("x-ce-maison-id", Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> market = Metadata.Key.of("x-ce-market-id", Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> selling = Metadata.Key.of("x-ce-selling-entity-id", Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> customer = Metadata.Key.of("x-ce-customer-id", Metadata.ASCII_STRING_MARSHALLER);
        Metadata.Key<String> session = Metadata.Key.of("x-ce-session-id", Metadata.ASCII_STRING_MARSHALLER);
        String headerCustomer = metadata.get(customer);
        if (headerCustomer != null && bodyCustomerId != null && !bodyCustomerId.isBlank()
            && !headerCustomer.equals(bodyCustomerId)) {
            throw Status.PERMISSION_DENIED.withDescription("Customer metadata mismatch").asRuntimeException();
        }
        String effectiveCustomer = headerCustomer != null ? headerCustomer : bodyCustomerId;
        try {
            return new CartOwnershipService.CartScope(metadata.get(tenant), metadata.get(maison),
                metadata.get(market), metadata.get(selling), effectiveCustomer, metadata.get(session));
        } catch (RuntimeException e) {
            throw Status.PERMISSION_DENIED.withDescription(e.getMessage()).asRuntimeException();
        }
    }

    private Status statusFor(Throwable e) {
        if (e instanceof com.deepcommerce.platform.error.DcException dc) {
            return switch (dc.getErrorCode()) {
                case NOT_FOUND -> Status.NOT_FOUND.withDescription(dc.getMessage());
                case FORBIDDEN, UNAUTHORIZED -> Status.PERMISSION_DENIED.withDescription(dc.getMessage());
                case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> Status.ABORTED.withDescription(dc.getMessage());
                default -> Status.INVALID_ARGUMENT.withDescription(dc.getMessage());
            };
        }
        if (e instanceof io.grpc.StatusRuntimeException sre) {
            return sre.getStatus();
        }
        return Status.INTERNAL.withDescription("Cart operation failed");
    }

    private void fail(StreamObserver<CartResponse> observer, Throwable e) {
        Status status = statusFor(e);
        if (status.getCode() == Status.Code.INTERNAL) {
            log.error("Cart gRPC operation failed", e);
        }
        observer.onError(status.asRuntimeException());
    }

    @Override
    public void createCart(CreateCartRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(request.getCustomerId());
            Cart cart = cartService.createCart(
                    "OnlineSales", request.getChannel(), "CNY", request.getStoreCode(),
                    scope.customerId(), null, null, null, null, null, scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void getCart(GetCartRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            Cart cart = cartService.findByCartNo(request.getCartId(), callerScope(null));
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void addItem(AddItemRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart cart = cartService.addItem(request.getCartId(), request.getSkuId(), request.getQty(),
                request.getLineServices(), null, null, scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void removeItem(RemoveItemRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart cart = cartService.removeItem(request.getCartId(), request.getLineId(), scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void updateItemQty(UpdateItemQtyRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart cart = cartService.updateItemQty(request.getCartId(), request.getLineId(), request.getQty(), scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void createExchange(CreateExchangeRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart cart = cartService.createCart("Exchange", "Web", "CNY", null, scope.customerId(),
                null, null, null, null, null, scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void checkout(CheckoutRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart existing = cartService.findByCartNo(request.getCartId(), scope);
            Cart cart = cartService.checkout(existing.getId(), request.getShippingAddress(),
                request.getBillingAddress(), request.getInvoiceType(), scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    @Override
    public void close(CloseRequest request, StreamObserver<CartResponse> responseObserver) {
        try {
            CartOwnershipService.CartScope scope = callerScope(null);
            Cart cart = cartService.closeCart(request.getCartId(), scope);
            responseObserver.onNext(toResponse(cart));
            responseObserver.onCompleted();
        } catch (Exception e) {
            fail(responseObserver, e);
        }
    }

    private CartResponse toResponse(Cart cart) {
        CartResponse.Builder builder = CartResponse.newBuilder()
                .setCartId(cart.getCartNo())
                .setStatus(cart.getCartStatus())
                .setChannel(cart.getChannel() != null ? cart.getChannel() : "")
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
