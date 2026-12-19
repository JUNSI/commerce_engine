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
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Admin-facing cart API for the trading workbench.
 * Paths mirror the frontend cartApi contract under /admin/api/v1/carts.
 */
@RestController
@RequestMapping("/admin/api/v1/carts")
@RequiredArgsConstructor
public class CartAdminController {

    private final CartService cartService;

    @PostMapping
    public Result<Cart> create(@RequestBody CreateCartRequest request,
                               @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                               @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                               @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                               @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId) {
        Cart cart = cartService.createCart(
                request.type(), request.channel(), request.currency(), request.store(),
                request.customerId(), request.masterCartId(), request.boutiqueCode(),
                request.createdBySalesRepId(), request.reservationExpiryDate(), request.orderReason(),
                tenantId, maisonId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<Cart>> list(@RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "10") int size,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = false) String marketId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = false) String sellingEntityId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = false) String customerId) {
        Pageable pageable = PageRequest.of(page, size);
        Page<Cart> carts = cartService.findAll(tenantId, maisonId, marketId, sellingEntityId, customerId, pageable);
        return Result.ok(carts, TraceContext.getOrCreate());
    }

    @GetMapping("/{cartNo}")
    public Result<Cart> get(@PathVariable String cartNo,
                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/{cartNo}/items")
    public Result<Cart> addItem(@PathVariable String cartNo,
                                @RequestBody AddItemRequest request,
                                @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.addItem(cartNo, request.skuId(), request.qty(), request.lineServices(), tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PutMapping("/{cartNo}/items/{lineId}")
    public Result<Cart> updateItem(@PathVariable String cartNo,
                                   @PathVariable String lineId,
                                   @RequestBody UpdateItemRequest request,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.updateItemQty(cartNo, lineId, request.qty(), tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @DeleteMapping("/{cartNo}/items/{lineId}")
    public Result<Cart> removeItem(@PathVariable String cartNo,
                                   @PathVariable String lineId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                   @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.removeItem(cartNo, lineId, tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @PostMapping("/{cartNo}/checkout")
    public Result<Cart> checkout(@PathVariable String cartNo,
                                 @RequestBody CheckoutRequest request,
                                 @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                 @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                 @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                 @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                 @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        Cart checkedOut = cartService.checkout(cart.getId(), request.shippingAddress(), request.billingAddress(), request.invoiceType(), tenantId, maisonId, customerId, marketId, sellingEntityId);
        return Result.ok(checkedOut, TraceContext.getOrCreate());
    }

    @GetMapping("/{cartNo}/items")
    public Result<List<CartItem>> listItems(@PathVariable String cartNo,
                                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_TENANT_ID, required = true) String tenantId,
                                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MAISON_ID, required = true) String maisonId,
                                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_MARKET_ID, required = true) String marketId,
                                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, required = true) String sellingEntityId,
                                            @RequestHeader(name = OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, required = true) String customerId) {
        Cart cart = cartService.findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        List<CartItem> items = cartService.findItemsByCartId(cart.getId());
        return Result.ok(items, TraceContext.getOrCreate());
    }

    public record CreateCartRequest(String type, String channel, String currency, String store,
                                     String customerId, String masterCartId, String boutiqueCode,
                                     String createdBySalesRepId, java.time.LocalDateTime reservationExpiryDate,
                                     String orderReason) {}
    public record AddItemRequest(String skuId, int qty, String lineServices) {}
    public record UpdateItemRequest(int qty) {}
    public record CheckoutRequest(String shippingAddress, String billingAddress, String invoiceType) {}
}
