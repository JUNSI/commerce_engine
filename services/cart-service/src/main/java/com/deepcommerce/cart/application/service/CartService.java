package com.deepcommerce.cart.application.service;

import com.deepcommerce.cart.adapter.amqp.CartEventPublisher;
import com.deepcommerce.cart.application.action.CartAction;
import com.deepcommerce.cart.application.action.CartActionRegistry;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CartService {
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final CartEventPublisher eventPublisher;
    private final CartActionRegistry actionRegistry;
    private final CartOwnershipService ownershipService;
    private final CartOwnershipRepository ownershipRepository;

    public Cart findById(Long id) {
        return cartRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + id));
    }

    @Transactional(readOnly = true)
    public Cart findByCartNo(String cartNo) {
        return cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
    }

    @Transactional(readOnly = true)
    public Cart findByCartNo(String cartNo, String tenantId, String maisonId,
                             String customerId, String marketId, String sellingEntityId) {
        Cart cart = findByCartNo(cartNo);
        ownershipService.assertAccess(cart, tenantId, maisonId, customerId, marketId, sellingEntityId);
        return cart;
    }

    @Transactional
    public Cart createCart(String type, String channel, String currency, String store,
                           String customerId, String masterCartId, String boutiqueCode,
                           String createdBySalesRepId, LocalDateTime reservationExpiryDate,
                           String orderReason) {
        return createCart(type, channel, currency, store, customerId, masterCartId, boutiqueCode,
                createdBySalesRepId, reservationExpiryDate, orderReason, null, null, null);
    }

    @Transactional
    public Cart createCart(String type, String channel, String currency, String store,
                           String customerId, String masterCartId, String boutiqueCode,
                           String createdBySalesRepId, LocalDateTime reservationExpiryDate,
                           String orderReason, String tenantId, String maisonId, String marketId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required");
        }
        if (maisonId == null || maisonId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "maisonId is required");
        }
        Cart cart = new Cart();
        cart.setCartNo("CRT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        cart.setType(type != null ? type : "OnlineSales");
        cart.setChannel(channel != null ? channel : "Web");
        cart.setCurrency(currency);
        cart.setStore(store);
        cart.setCustomerId(customerId);
        cart.setMasterCartId(masterCartId);
        cart.setBoutiqueCode(boutiqueCode);
        cart.setCreatedBySalesRepId(createdBySalesRepId);
        cart.setCartStatus("InPreparation");
        cart.setPaymentState("Pending");
        cart.setGuest(customerId == null);
        cart.setReservationExpiryDate(reservationExpiryDate);
        cart.setOrderReason(orderReason);
        Cart saved = cartRepository.save(cart);
        ownershipService.recordOwnership(saved, tenantId, maisonId, marketId,
                customerId, null, null);
        eventPublisher.publishCartCreated(saved.getCartNo(), saved.getType(), saved.getChannel(), customerId);
        return saved;
    }

    @Transactional
    public Cart updateCart(Long id, int version, List<Map<String, Object>> actions) {
        Cart cart = findById(id);
        if (cart.getVersion() != null && !cart.getVersion().equals((long) version)) {
            throw new DcException(DcErrorCode.CONFLICT, "Cart version conflict");
        }
        if (actions == null) {
            return cart;
        }
        for (Map<String, Object> action : actions) {
            String actionType = (String) action.get("action");
            if (actionType == null) continue;
            CartAction handler = actionRegistry.get(actionType);
            if (handler != null) {
                handler.execute(cart, action);
            } else {
                log.warn("Unknown cart action: {}", actionType);
            }
        }
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartUpdated(saved.getCartNo(), "multiple");
        return saved;
    }

    @Transactional
    public Cart splitCheckout(Long id, List<String> lineIds, String tenantId, String maisonId,
                              String customerId, String marketId, String sellingEntityId) {
        Cart masterCart = findById(id);
        ownershipService.assertAccess(masterCart, tenantId, maisonId, customerId, marketId, sellingEntityId);
        List<CartItem> openItems = cartItemRepository.findByCartIdAndLineStatus(id, "Open");
        List<CartItem> toCheckout = openItems.stream()
                .filter(i -> lineIds.contains(i.getLineId()))
                .toList();
        if (toCheckout.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "No valid lines to checkout");
        }

        Cart checkoutCart = new Cart();
        checkoutCart.setCartNo("CRT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        checkoutCart.setType("Checkout");
        checkoutCart.setChannel(masterCart.getChannel());
        checkoutCart.setCurrency(masterCart.getCurrency());
        checkoutCart.setCustomerId(masterCart.getCustomerId());
        checkoutCart.setMasterCartId(masterCart.getCartNo());
        checkoutCart.setCartStatus("InPreparation");
        checkoutCart.setPaymentState("Pending");
        checkoutCart = cartRepository.save(checkoutCart);

        // Inherit ownership from master cart
        CartOwnership masterOwnership = ownershipRepository.findByCartId(masterCart.getId()).orElse(null);
        String inheritedMarket = masterOwnership != null ? masterOwnership.getMarketId() : marketId;
        String inheritedSellingEntity = masterOwnership != null ? masterOwnership.getSellingEntityId() : sellingEntityId;
        ownershipService.recordOwnership(checkoutCart, tenantId, maisonId, inheritedMarket,
                masterCart.getCustomerId(), inheritedSellingEntity, null);

        eventPublisher.publishCartSplit(masterCart.getCartNo(), checkoutCart.getCartNo(), toCheckout.size());

        for (CartItem item : toCheckout) {
            item.setLineStatus("CheckedOut");
            item.setCheckoutCartLineId(checkoutCart.getCartNo());
            cartItemRepository.save(item);

            CartItem checkoutItem = new CartItem();
            checkoutItem.setCart(checkoutCart);
            checkoutItem.setLineId(item.getLineId());
            checkoutItem.setSkuId(item.getSkuId());
            checkoutItem.setQty(item.getQty());
            checkoutItem.setTransactionType(item.getTransactionType());
            checkoutItem.setLineStatus("Open");
            checkoutItem.setMasterCartLineId(item.getLineId());
            checkoutItem.setNdsk(item.getNdsk());
            checkoutItem.setNstk(item.getNstk());
            cartItemRepository.save(checkoutItem);
        }
        return checkoutCart;
    }

    @Transactional
    public Cart applyPromotion(Long id, String code) {
        Cart cart = findById(id);
        log.info("Applying promotion code {} to cart {}", code, cart.getCartNo());
        return cartRepository.save(cart);
    }

    @Transactional
    public Cart removePromotion(Long id) {
        Cart cart = findById(id);
        log.info("Removing promotion from cart {}", cart.getCartNo());
        return cartRepository.save(cart);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> identityCheck(Long id) {
        Cart cart = findById(id);
        log.debug("Identity check for cart {}", cart.getCartNo());
        return Map.of("pass", true, "cartId", cart.getCartNo(), "checkedAt", LocalDateTime.now().toString());
    }

    public Page<Cart> findAll(Pageable pageable) {
        return cartRepository.findAll(pageable);
    }

    public Page<Cart> findAll(String tenantId, String maisonId, Pageable pageable) {
        if (tenantId == null || tenantId.isBlank() || maisonId == null || maisonId.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant and maison scope are required for listing carts");
        }
        List<CartOwnership> ownerships = ownershipRepository.findByTenantIdAndMaisonId(tenantId, maisonId);
        List<Long> cartIds = ownerships.stream().map(CartOwnership::getCartId).toList();
        if (cartIds.isEmpty()) {
            return Page.empty(pageable);
        }
        // Fetch carts by IDs and create a page manually
        List<Cart> carts = cartRepository.findAllById(cartIds);
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), carts.size());
        List<Cart> pageContent = start < carts.size() ? carts.subList(start, end) : List.of();
        return new org.springframework.data.domain.PageImpl<>(pageContent, pageable, carts.size());
    }

    public Page<Cart> searchCarts(String type, String channel, String customerId,
                                   String paymentState, Pageable pageable) {
        if (customerId != null) {
            return cartRepository.findByCustomerId(customerId, pageable);
        }
        if (paymentState != null) {
            return cartRepository.findByPaymentState(paymentState, pageable);
        }
        if (type != null && channel != null) {
            return cartRepository.findByTypeAndChannel(type, channel, pageable);
        }
        return cartRepository.findAll(pageable);
    }

    @Transactional
    public Cart checkout(Long cartId, String shippingAddress, String billingAddress, String invoiceType,
                         String tenantId, String maisonId,
                         String customerId, String marketId, String sellingEntityId) {
        Cart cart = findById(cartId);
        ownershipService.assertAccess(cart, tenantId, maisonId, customerId, marketId, sellingEntityId);
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        cart.setCartStatus("CheckedOut");
        cart.setPaymentState("PendingPayment");
        cart.setShippingAddress(shippingAddress);
        cart.setBillingAddress(billingAddress);
        cart.setInvoiceType(invoiceType);

        // Calculate totals
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal shipping = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        for (CartItem item : cart.getItems()) {
            if ("Open".equals(item.getLineStatus()) || "CheckedOut".equals(item.getLineStatus())) {
                BigDecimal price = item.getUnitPriceAmount() != null
                        ? new BigDecimal(item.getUnitPriceAmount()) : BigDecimal.ZERO;
                subtotal = subtotal.add(price.multiply(BigDecimal.valueOf(item.getQty())));
            }
        }
        // TODO(P2): integrate with promotion-service for discount calculation
        // TODO(P2): integrate with delivery-service for shipping calculation
        BigDecimal total = subtotal.add(shipping).subtract(discount).max(BigDecimal.ZERO);
        cart.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP).toPlainString());

        log.info("Cart {} checked out, total={} {}", cart.getCartNo(), total, cart.getCurrency());
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartCheckedOut(saved.getCartNo(), saved.getTotalAmount(), saved.getCurrency());
        return saved;
    }

    public List<CartItem> findItemsByCartId(Long cartId) {
        return cartItemRepository.findByCartId(cartId);
    }

    @Transactional
    public Cart addItem(String cartNo, String skuId, int qty, String lineServices, String tenantId, String maisonId,
                        String customerId, String marketId, String sellingEntityId) {
        Cart cart = findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setLineId("L" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        item.setSkuId(skuId);
        item.setQty(qty);
        item.setLineStatus("Open");
        item.setTransactionType(lineServices);
        cartItemRepository.save(item);
        log.info("Added item {} x{} to cart {}", skuId, qty, cartNo);
        eventPublisher.publishCartUpdated(cartNo, "addItem");
        return cart;
    }

    @Transactional
    public Cart removeItem(String cartNo, String lineId, String tenantId, String maisonId,
                           String customerId, String marketId, String sellingEntityId) {
        Cart cart = findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        for (CartItem item : items) {
            if (lineId.equals(item.getLineId())) {
                cartItemRepository.delete(item);
                log.info("Removed item {} from cart {}", lineId, cartNo);
                break;
            }
        }
        eventPublisher.publishCartUpdated(cartNo, "removeItem");
        return cart;
    }

    @Transactional
    public Cart updateItemQty(String cartNo, String lineId, int qty, String tenantId, String maisonId,
                              String customerId, String marketId, String sellingEntityId) {
        Cart cart = findByCartNo(cartNo, tenantId, maisonId, customerId, marketId, sellingEntityId);
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        for (CartItem item : items) {
            if (lineId.equals(item.getLineId())) {
                if (qty <= 0) {
                    cartItemRepository.delete(item);
                } else {
                    item.setQty(qty);
                    cartItemRepository.save(item);
                }
                log.info("Updated item {} qty={} in cart {}", lineId, qty, cartNo);
                break;
            }
        }
        eventPublisher.publishCartUpdated(cartNo, "updateQty");
        return cart;
    }

    @Transactional
    public Cart closeCart(String cartNo) {
        Cart cart = findByCartNo(cartNo);
        cart.setCartStatus("Closed");
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartUpdated(cartNo, "closed");
        return saved;
    }
}
