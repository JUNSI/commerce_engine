package com.deepcommerce.cart.adapter.web;

import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CartController {
    private final CartService service;

    @PostMapping("/carts")
    public Result<Cart> create(@RequestBody CreateCartRequest request,
                               @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Cart cart = service.createCart(
                request.type(), request.channel(), request.currency(), request.store(),
                request.customerId(), request.masterCartId(), request.boutiqueCode(),
                request.createdBySalesRepId(), request.reservationExpiryDate(), request.orderReason());
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @GetMapping("/carts")
    public Result<Page<Cart>> search(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "customerId", required = false) String customerId,
            @RequestParam(name = "paymentState", required = false) String paymentState,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        Page<Cart> carts = service.searchCarts(type, channel, customerId, paymentState, pageable);
        return Result.ok(carts, TraceContext.getOrCreate());
    }

    @GetMapping("/carts/{id}")
    public Result<Cart> get(@PathVariable Long id) {
        Cart cart = service.findById(id);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}")
    public Result<Cart> update(@PathVariable Long id,
                               @RequestParam(name = "version", required = true) int version,
                               @RequestBody UpdateCartRequest request) {
        Cart cart = service.updateCart(id, version, request.actions());
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}/split-checkout")
    public Result<Cart> splitCheckout(@PathVariable Long id, @RequestBody SplitCheckoutRequest request,
                                       @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                       @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                       @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                       @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                       @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart checkoutCart = service.splitCheckout(id, request.lineIds(), tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(checkoutCart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}/promotions/apply")
    public Result<Cart> applyPromotion(@PathVariable Long id, @RequestBody PromotionRequest request) {
        Cart cart = service.applyPromotion(id, request.code());
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}/promotions/remove")
    public Result<Cart> removePromotion(@PathVariable Long id) {
        Cart cart = service.removePromotion(id);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}/checkout")
    public Result<Cart> checkout(@PathVariable Long id,
                                  @RequestBody CheckoutRequest request,
                                  @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                  @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                  @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                  @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                  @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = service.checkout(id, request.shippingAddress(), request.billingAddress(), request.invoiceType(), tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/carts/{id}/identity-check")
    public Result<Map<String, Object>> identityCheck(@PathVariable Long id) {
        Map<String, Object> result = service.identityCheck(id);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @PostMapping("/in-store/key/{storeKey}/carts")
    public Result<Cart> createRetailCart(@PathVariable String storeKey,
                                          @RequestBody CreateCartRequest request) {
        Cart cart = service.createCart(
                request.type() != null ? request.type() : "OnlineSales",
                "Retail",
                request.currency(),
                storeKey,
                request.customerId(),
                request.masterCartId(),
                request.boutiqueCode(),
                request.createdBySalesRepId(),
                request.reservationExpiryDate(),
                request.orderReason());
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @GetMapping("/in-store/key/{storeKey}/carts/{cartId}")
    public Result<Cart> getRetailCart(@PathVariable String storeKey, @PathVariable Long cartId) {
        Cart cart = service.findById(cartId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/in-store/key/{storeKey}/carts/{cartId}")
    public Result<Cart> updateRetailCart(@PathVariable String storeKey,
                                          @PathVariable Long cartId,
                                          @RequestParam(name = "version", required = true) int version,
                                          @RequestBody UpdateCartRequest request) {
        Cart cart = service.updateCart(cartId, version, request.actions());
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    public record CreateCartRequest(String type, String channel, String currency, String store,
                                     String customerId, String masterCartId, String boutiqueCode,
                                     String createdBySalesRepId, LocalDateTime reservationExpiryDate,
                                     String orderReason) {}
    public record UpdateCartRequest(List<Map<String, Object>> actions) {}
    public record SplitCheckoutRequest(List<String> lineIds) {}
    public record PromotionRequest(String code) {}
    public record CheckoutRequest(String shippingAddress, String billingAddress, String invoiceType) {}
}
