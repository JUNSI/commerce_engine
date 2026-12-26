package com.deepcommerce.cart.adapter.web;

import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.entity.CartLineLink;
import com.deepcommerce.common.web.idempotency.Idempotent;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CartController {
    private final CartService service;

    private CartOwnershipService.CartScope scope(HttpServletRequest http, String bodyCustomerId) {
        String tenantId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID));
        String maisonId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_MAISON_ID));
        String marketId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_MARKET_ID));
        String sellingEntityId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID));
        String customerId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID));
        String sessionId = trim(http.getHeader(OwnershipEnforcementFilter.HEADER_SESSION_ID));
        if (customerId != null && bodyCustomerId != null && !bodyCustomerId.isBlank()
            && !customerId.equals(bodyCustomerId)) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Customer header does not match request customer");
        }
        if (customerId == null && bodyCustomerId != null && !bodyCustomerId.isBlank()) {
            customerId = bodyCustomerId;
        }
        return new CartOwnershipService.CartScope(tenantId, maisonId, marketId, sellingEntityId,
            customerId, sessionId);
    }

    private static String trim(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts")
    public Result<Cart> create(@RequestBody CreateCartRequest request,
                               @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                               HttpServletRequest http) {
        CartOwnershipService.CartScope scope = scope(http, request.customerId());
        Cart cart = service.createCart(
                request.type(), request.channel(), request.currency(), request.store(),
                scope.customerId(), request.masterCartId(), request.boutiqueCode(),
                request.createdBySalesRepId(), request.reservationExpiryDate(), request.orderReason(),
                scope);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carts")
    public Result<Page<Cart>> search(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            HttpServletRequest http) {
        Pageable pageable = PageRequest.of(page, Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        Page<Cart> carts = service.findAll(scope(http, null), pageable);
        return Result.ok(carts, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carts/{id}")
    public Result<Cart> get(@PathVariable Long id, HttpServletRequest http) {
        Cart cart = service.findById(id, scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carts/by-no/{cartNo}")
    public Result<Cart> getByNo(@PathVariable String cartNo, HttpServletRequest http) {
        Cart cart = service.findByCartNo(cartNo, scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}")
    public Result<Cart> update(@PathVariable Long id,
                               @RequestParam(name = "version", required = true) int version,
                               @RequestBody UpdateCartRequest request,
                               HttpServletRequest http) {
        Cart cart = service.updateCart(id, version, request.actions(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}/split-checkout")
    @Idempotent
    public Result<Cart> splitCheckout(@PathVariable Long id, @RequestBody SplitCheckoutRequest request,
                                      HttpServletRequest http) {
        List<CartService.SplitLine> lines = request.toLines();
        Cart checkoutCart = service.splitCheckout(id, lines, scope(http, null));
        return Result.ok(checkoutCart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carts/{id}/line-links")
    public Result<List<CartLineLink>> lineLinks(@PathVariable Long id, HttpServletRequest http) {
        return Result.ok(service.findLineLinks(id, scope(http, null)), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}/promotions/apply")
    public Result<Cart> applyPromotion(@PathVariable Long id, @RequestBody PromotionRequest request,
                                       HttpServletRequest http) {
        Cart cart = service.applyPromotion(id, request.code(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}/promotions/remove")
    public Result<Cart> removePromotion(@PathVariable Long id, HttpServletRequest http) {
        Cart cart = service.removePromotion(id, scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}/checkout")
    @Idempotent
    public Result<Cart> checkout(@PathVariable Long id,
                                 @RequestBody CheckoutRequest request,
                                 HttpServletRequest http) {
        Cart cart = service.checkout(id, request.shippingAddress(), request.billingAddress(),
            request.invoiceType(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{id}/identity-check")
    public Result<Map<String, Object>> identityCheck(@PathVariable Long id, HttpServletRequest http) {
        Map<String, Object> result = service.identityCheck(id, scope(http, null));
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/carts/{id}/items")
    public Result<List<CartItem>> items(@PathVariable Long id, HttpServletRequest http) {
        return Result.ok(service.findItemsByCartId(id, scope(http, null)), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/carts/{cartNo}/items")
    public Result<Cart> addItem(@PathVariable String cartNo, @RequestBody AddItemRequest request,
                                HttpServletRequest http) {
        Cart cart = service.addItem(cartNo, request.skuId(), request.qty(), request.lineServices(),
            request.unitPriceAmount(), request.unitPriceCurrency(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PutMapping("/carts/{cartNo}/items/{lineId}")
    public Result<Cart> updateItem(@PathVariable String cartNo, @PathVariable String lineId,
                                   @RequestBody UpdateItemRequest request, HttpServletRequest http) {
        Cart cart = service.updateItemQty(cartNo, lineId, request.qty(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @DeleteMapping("/carts/{cartNo}/items/{lineId}")
    public Result<Cart> removeItem(@PathVariable String cartNo, @PathVariable String lineId,
                                   HttpServletRequest http) {
        Cart cart = service.removeItem(cartNo, lineId, scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/in-store/key/{storeKey}/carts")
    public Result<Cart> createRetailCart(@PathVariable String storeKey,
                                         @RequestBody CreateCartRequest request,
                                         HttpServletRequest http) {
        CartOwnershipService.CartScope scope = scope(http, request.customerId());
        Cart cart = service.createCart(
                request.type() != null ? request.type() : "InStore",
                "Retail",
                request.currency(),
                storeKey,
                scope.customerId(),
                request.masterCartId(),
                request.boutiqueCode(),
                request.createdBySalesRepId(),
                request.reservationExpiryDate(),
                request.orderReason(),
                scope);
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/in-store/key/{storeKey}/carts/{cartId}")
    public Result<Cart> getRetailCart(@PathVariable String storeKey, @PathVariable Long cartId,
                                      HttpServletRequest http) {
        Cart cart = service.findById(cartId, scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/in-store/key/{storeKey}/carts/{cartId}")
    public Result<Cart> updateRetailCart(@PathVariable String storeKey,
                                         @PathVariable Long cartId,
                                         @RequestParam(name = "version", required = true) int version,
                                         @RequestBody UpdateCartRequest request,
                                         HttpServletRequest http) {
        Cart cart = service.updateCart(cartId, version, request.actions(), scope(http, null));
        return Result.ok(cart, TraceContext.getOrCreate());
    }

    public record CreateCartRequest(String type, String channel, String currency, String store,
                                     String customerId, String masterCartId, String boutiqueCode,
                                     String createdBySalesRepId, LocalDateTime reservationExpiryDate,
                                     String orderReason) {}
    public record UpdateCartRequest(List<Map<String, Object>> actions) {}
    public record SplitLineRequest(String lineId, Integer quantity, Long version) {}
    public record SplitCheckoutRequest(List<SplitLineRequest> lines, List<String> lineIds) {
        public List<CartService.SplitLine> toLines() {
            List<CartService.SplitLine> result = new ArrayList<>();
            if (lines != null) {
                for (SplitLineRequest line : lines) {
                    if (line == null) {
                        result.add(null);
                    } else {
                        result.add(new CartService.SplitLine(line.lineId(), line.quantity(), line.version()));
                    }
                }
            }
            if (lineIds != null) {
                for (String lineId : lineIds) {
                    result.add(new CartService.SplitLine(lineId, null, null));
                }
            }
            return result;
        }
    }
    public record PromotionRequest(String code) {}
    public record CheckoutRequest(String shippingAddress, String billingAddress, String invoiceType) {}
    public record AddItemRequest(String skuId, int qty, String lineServices,
                                 String unitPriceAmount, String unitPriceCurrency) {}
    public record UpdateItemRequest(int qty) {}
}
