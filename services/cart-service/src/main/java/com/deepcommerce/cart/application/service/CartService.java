package com.deepcommerce.cart.application.service;

import com.deepcommerce.cart.adapter.amqp.CartEventPublisher;
import com.deepcommerce.cart.application.action.CartAction;
import com.deepcommerce.cart.application.action.CartActionRegistry;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.entity.CartLineLink;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartLineLinkRepository;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CartService {
    public record SplitLine(String lineId, Integer quantity, Long version) {
        public SplitLine(String lineId, Integer quantity) {
            this(lineId, quantity, null);
        }
    }

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final CartLineLinkRepository cartLineLinkRepository;
    private final CartEventPublisher eventPublisher;
    private final CartActionRegistry actionRegistry;
    private final CartOwnershipService ownershipService;

    private Cart requireById(Long id) {
        return cartRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + id));
    }

    private Cart requireByCartNo(String cartNo) {
        return cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
    }

    public Cart findById(Long id, CartOwnershipService.CartScope scope) {
        Cart cart = requireById(id);
        ownershipService.assertAccess(cart, scope);
        return cart;
    }

    public Cart findByCartNo(String cartNo, CartOwnershipService.CartScope scope) {
        Cart cart = requireByCartNo(cartNo);
        ownershipService.assertAccess(cart, scope);
        return cart;
    }

    @Transactional
    public Cart createCart(String type, String channel, String currency, String store,
                           String customerId, String masterCartId, String boutiqueCode,
                           String createdBySalesRepId, LocalDateTime reservationExpiryDate,
                           String orderReason, CartOwnershipService.CartScope scope) {
        if (masterCartId != null && !masterCartId.isBlank()) {
            Cart master = requireByCartNo(masterCartId);
            ownershipService.assertAccess(master, scope);
        }
        Cart cart = new Cart();
        cart.setCartNo("CRT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        cart.setType(type != null ? type : "OnlineSales");
        cart.setChannel(channel != null ? channel : "Web");
        cart.setCurrency(currency != null ? currency : "CNY");
        cart.setStore(store);
        cart.setCustomerId(customerId != null ? customerId : scope.customerId());
        cart.setMasterCartId(masterCartId);
        cart.setBoutiqueCode(boutiqueCode);
        cart.setCreatedBySalesRepId(createdBySalesRepId);
        cart.setCartStatus("InPreparation");
        cart.setPaymentState("Pending");
        cart.setGuest(cart.getCustomerId() == null || cart.getCustomerId().isBlank());
        cart.setReservationExpiryDate(reservationExpiryDate);
        cart.setOrderReason(orderReason);
        Cart saved = cartRepository.save(cart);
        ownershipService.recordOwnership(saved, scope);
        eventPublisher.publishCartCreated(saved.getCartNo(), saved.getType(), saved.getChannel(), saved.getCustomerId());
        return saved;
    }

    @Transactional
    public Cart updateCart(Long id, int version, List<Map<String, Object>> actions, CartOwnershipService.CartScope scope) {
        Cart cart = requireById(id);
        ownershipService.assertAccess(cart, scope);
        if (cart.getVersion() != null && !cart.getVersion().equals((long) version)) {
            throw new DcException(DcErrorCode.CONFLICT, "Cart version conflict");
        }
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        if (actions == null || actions.isEmpty()) {
            return cart;
        }
        for (Map<String, Object> action : actions) {
            String actionType = action == null ? null : (String) action.get("action");
            if (actionType == null || actionType.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Cart action type is required");
            }
            CartAction handler = actionRegistry.get(actionType);
            if (handler == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported cart action: " + actionType);
            }
            handler.execute(cart, action);
        }
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartUpdated(saved.getCartNo(), "multiple");
        return saved;
    }

    @Transactional
    public Cart splitCheckout(Long id, List<SplitLine> lines, CartOwnershipService.CartScope scope) {
        Cart masterCart = cartRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + id));
        ownershipService.assertAccess(masterCart, scope);
        if (!"InPreparation".equals(masterCart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        if ("Checkout".equalsIgnoreCase(masterCart.getType())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "A checkout cart cannot be split again");
        }
        if (lines == null || lines.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "At least one checkout line is required");
        }

        Map<String, Integer> requested = new LinkedHashMap<>();
        for (SplitLine line : lines) {
            if (line == null || line.lineId() == null || line.lineId().isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Checkout lineId is required");
            }
            int qty = line.quantity() == null ? 0 : line.quantity();
            if (qty <= 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Checkout quantity must be positive for line: " + line.lineId());
            }
            if (requested.put(line.lineId(), qty) != null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Duplicate checkout line: " + line.lineId());
            }
        }

        Map<String, SplitLine> requestedLines = new LinkedHashMap<>();
        for (SplitLine line : lines) {
            requestedLines.put(line.lineId(), line);
        }

        List<CartItem> openItems = cartItemRepository.findByCartIdAndLineStatus(id, "Open");
        Map<String, CartItem> openByLineId = new LinkedHashMap<>();
        for (CartItem item : openItems) {
            openByLineId.put(item.getLineId(), item);
        }
        List<CartItem> selected = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            CartItem item = openByLineId.get(entry.getKey());
            if (item == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Line is not open or does not belong to the master cart: " + entry.getKey());
            }
            int qty = item.getQty() == null ? 0 : item.getQty();
            if (entry.getValue() > qty) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Checkout quantity exceeds available quantity for line: " + entry.getKey());
            }
            requireLinePrice(item, masterCart.getCurrency());
            selected.add(item);
        }

        String checkoutCartNo = "CRT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase();
        Cart checkoutCart = new Cart();
        checkoutCart.setCartNo(checkoutCartNo);
        checkoutCart.setType("Checkout");
        checkoutCart.setChannel(masterCart.getChannel());
        checkoutCart.setSubChannel(masterCart.getSubChannel());
        checkoutCart.setCurrency(masterCart.getCurrency());
        checkoutCart.setStore(masterCart.getStore());
        checkoutCart.setBoutiqueCode(masterCart.getBoutiqueCode());
        checkoutCart.setCustomerId(masterCart.getCustomerId());
        checkoutCart.setCustomerExternalId(masterCart.getCustomerExternalId());
        checkoutCart.setGuest(masterCart.getGuest());
        checkoutCart.setMasterCartId(masterCart.getCartNo());
        checkoutCart.setCreatedBySalesRepId(masterCart.getCreatedBySalesRepId());
        checkoutCart.setOrderReason(masterCart.getOrderReason());
        checkoutCart.setReservationExpiryDate(masterCart.getReservationExpiryDate());
        checkoutCart.setShippingAddress(masterCart.getShippingAddress());
        checkoutCart.setBillingAddress(masterCart.getBillingAddress());
        checkoutCart.setInvoiceType(masterCart.getInvoiceType());
        checkoutCart.setShippingAddressSnapshot(masterCart.getShippingAddressSnapshot());
        checkoutCart.setBillingAddressSnapshot(masterCart.getBillingAddressSnapshot());
        checkoutCart.setConsents(masterCart.getConsents());
        checkoutCart.setComments(masterCart.getComments());
        checkoutCart.setEddPreference(masterCart.getEddPreference());
        checkoutCart.setCartStatus("InPreparation");
        checkoutCart.setPaymentState("Pending");
        checkoutCart = cartRepository.save(checkoutCart);
        ownershipService.recordOwnership(checkoutCart, scope);

        BigDecimal total = BigDecimal.ZERO;
        List<CartLineLink> links = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            CartItem masterItem = openByLineId.get(entry.getKey());
            SplitLine requestedLine = requestedLines.get(entry.getKey());
            if (requestedLine != null && requestedLine.version() != null
                && masterItem.getVersion() != null
                && !masterItem.getVersion().equals(requestedLine.version())) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Line version conflict for line: " + entry.getKey());
            }
            BigDecimal unitPrice = requireLinePrice(masterItem, masterCart.getCurrency());
            int splitQty = entry.getValue();
            int remaining = masterItem.getQty() - splitQty;

            String checkoutLineId = "LI" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
            CartItem checkoutItem = new CartItem();
            checkoutItem.setCart(checkoutCart);
            checkoutItem.setLineId(checkoutLineId);
            checkoutItem.setSkuId(masterItem.getSkuId());
            checkoutItem.setQty(splitQty);
            checkoutItem.setTransactionType(masterItem.getTransactionType());
            checkoutItem.setLineStatus("Open");
            checkoutItem.setMasterCartLineId(masterItem.getLineId());
            checkoutItem.setNdsk(masterItem.getNdsk());
            checkoutItem.setNstk(masterItem.getNstk());
            checkoutItem.setParentLineId(masterItem.getParentLineId());
            checkoutItem.setReservationExpiryDate(masterItem.getReservationExpiryDate());
            checkoutItem.setUnitPriceAmount(masterItem.getUnitPriceAmount());
            checkoutItem.setUnitPriceCurrency(masterItem.getUnitPriceCurrency());
            checkoutItem.setVasServices(masterItem.getVasServices());
            checkoutItem.setPriceBreakdown(masterItem.getPriceBreakdown());
            CartItem savedCheckoutItem = cartItemRepository.save(checkoutItem);
            checkoutCart.getItems().add(savedCheckoutItem);

            if (remaining == 0) {
                masterItem.setLineStatus("CheckedOut");
            } else {
                masterItem.setQty(remaining);
            }
            // Bidirectional reference: master line points at its latest checkout line;
            // the append-only cart_line_links table retains every partial split.
            masterItem.setCheckoutCartLineId(checkoutLineId);
            cartItemRepository.save(masterItem);

            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(splitQty))
                    .setScale(2, RoundingMode.HALF_UP);
            total = total.add(lineTotal);

            CartLineLink link = new CartLineLink();
            link.setMasterCartId(masterCart.getCartNo());
            link.setMasterLineId(masterItem.getLineId());
            link.setCheckoutCartId(checkoutCartNo);
            link.setCheckoutLineId(checkoutLineId);
            link.setQty(splitQty);
            link.setCheckoutCartDbId(checkoutCart.getId());
            links.add(link);
        }
        cartLineLinkRepository.saveAll(links);
        checkoutCart.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP).toPlainString());
        cartRepository.save(checkoutCart);
        eventPublisher.publishCartSplit(masterCart.getCartNo(), checkoutCart.getCartNo(), selected.size());
        return checkoutCart;
    }

    @Transactional
    public Cart applyPromotion(Long id, String code, CartOwnershipService.CartScope scope) {
        Cart cart = requireById(id);
        ownershipService.assertAccess(cart, scope);
        throw new DcException(DcErrorCode.INVALID_REQUEST,
            "Promotion validation is not integrated; promotion code was not applied");
    }

    @Transactional
    public Cart removePromotion(Long id, CartOwnershipService.CartScope scope) {
        Cart cart = requireById(id);
        ownershipService.assertAccess(cart, scope);
        throw new DcException(DcErrorCode.INVALID_REQUEST,
            "Promotion integration is not available; no promotion was removed");
    }

    public Map<String, Object> identityCheck(Long id, CartOwnershipService.CartScope scope) {
        Cart cart = findById(id, scope);
        if (Boolean.TRUE.equals(cart.getGuest())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Guest identity check requires customer authentication");
        }
        return Map.of("pass", true, "cartId", cart.getCartNo(), "checkedAt", LocalDateTime.now().toString());
    }

    public Page<Cart> findAll(CartOwnershipService.CartScope scope, Pageable pageable) {
        Long customerKey = parseLong(scope.customerId());
        return cartRepository.findAllByScope(scope.tenantId(), scope.maisonId(), scope.marketId(),
            scope.sellingEntityId(), customerKey, scope.sessionId(), pageable);
    }

    public List<CartLineLink> findLineLinks(Long cartId, CartOwnershipService.CartScope scope) {
        Cart cart = findById(cartId, scope);
        List<CartLineLink> links = new ArrayList<>();
        links.addAll(cartLineLinkRepository.findByMasterCartId(cart.getCartNo()));
        links.addAll(cartLineLinkRepository.findByCheckoutCartId(cart.getCartNo()));
        return links;
    }

    @Transactional
    public Cart checkout(Long cartId, String shippingAddress, String billingAddress, String invoiceType,
                         CartOwnershipService.CartScope scope) {
        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartId));
        ownershipService.assertAccess(cart, scope);
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        List<CartItem> items = cartItemRepository.findByCartId(cartId);
        if (items.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Cart has no items to checkout");
        }
        BigDecimal subtotal = BigDecimal.ZERO;
        int openLines = 0;
        for (CartItem item : items) {
            if (!"Open".equals(item.getLineStatus())) {
                continue;
            }
            openLines++;
            if (item.getQty() == null || item.getQty() <= 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid item quantity for line: " + item.getLineId());
            }
            BigDecimal price = requireLinePrice(item, cart.getCurrency());
            subtotal = subtotal.add(price.multiply(BigDecimal.valueOf(item.getQty())));
            item.setLineStatus("CheckedOut");
            cartItemRepository.save(item);
        }
        if (openLines == 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Cart has no open lines to checkout");
        }
        if (subtotal.signum() < 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Cart total cannot be negative");
        }
        cart.setCartStatus("CheckedOut");
        cart.setPaymentState("PendingPayment");
        cart.setShippingAddress(shippingAddress);
        cart.setBillingAddress(billingAddress);
        cart.setInvoiceType(invoiceType);
        cart.setTotalAmount(subtotal.setScale(2, RoundingMode.HALF_UP).toPlainString());
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartCheckedOut(saved.getCartNo(), saved.getTotalAmount(), saved.getCurrency());
        return saved;
    }

    public List<CartItem> findItemsByCartId(Long cartId, CartOwnershipService.CartScope scope) {
        Cart cart = findById(cartId, scope);
        return cartItemRepository.findByCartId(cart.getId());
    }

    @Transactional
    public Cart addItem(String cartNo, String skuId, int qty, String lineServices, String unitPriceAmount,
                        String unitPriceCurrency, CartOwnershipService.CartScope scope) {
        Cart cart = cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
        ownershipService.assertAccess(cart, scope);
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        if (skuId == null || skuId.isBlank() || qty <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "skuId and positive qty are required");
        }
        BigDecimal price = null;
        if (unitPriceAmount != null && !unitPriceAmount.isBlank()) {
            try {
                price = new BigDecimal(unitPriceAmount);
            } catch (NumberFormatException e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid unit price");
            }
            if (price.signum() < 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unit price cannot be negative");
            }
        }
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setLineId("LI" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        item.setSkuId(skuId);
        item.setQty(qty);
        item.setLineStatus("Open");
        item.setTransactionType(lineServices != null && !lineServices.isBlank() ? lineServices : "Standard");
        if (lineServices != null && !lineServices.isBlank()) {
            item.setVasServices("{\"lineServices\":\"" + lineServices.replace("\"", "") + "\"}");
        }
        item.setUnitPriceAmount(price == null ? null : price.setScale(2, RoundingMode.HALF_UP).toPlainString());
        item.setUnitPriceCurrency(unitPriceCurrency != null && !unitPriceCurrency.isBlank()
            ? unitPriceCurrency : cart.getCurrency());
        item.setNdsk(Boolean.FALSE);
        item.setNstk(Boolean.FALSE);
        cartItemRepository.save(item);
        eventPublisher.publishCartUpdated(cartNo, "addItem");
        return cart;
    }

    @Transactional
    public Cart removeItem(String cartNo, String lineId, CartOwnershipService.CartScope scope) {
        Cart cart = cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
        ownershipService.assertAccess(cart, scope);
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        boolean found = false;
        for (CartItem item : items) {
            if (lineId.equals(item.getLineId()) && "Open".equals(item.getLineStatus())) {
                cartItemRepository.delete(item);
                found = true;
                break;
            }
        }
        if (!found) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Open cart line not found: " + lineId);
        }
        eventPublisher.publishCartUpdated(cartNo, "removeItem");
        return cart;
    }

    @Transactional
    public Cart updateItemQty(String cartNo, String lineId, int qty, CartOwnershipService.CartScope scope) {
        Cart cart = cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
        ownershipService.assertAccess(cart, scope);
        if (!"InPreparation".equals(cart.getCartStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Cart is not in preparation state");
        }
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        CartItem found = null;
        for (CartItem item : items) {
            if (lineId.equals(item.getLineId()) && "Open".equals(item.getLineStatus())) {
                found = item;
                break;
            }
        }
        if (found == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Open cart line not found: " + lineId);
        }
        if (qty <= 0) {
            cartItemRepository.delete(found);
        } else {
            found.setQty(qty);
            cartItemRepository.save(found);
        }
        eventPublisher.publishCartUpdated(cartNo, "updateQty");
        return cart;
    }

    @Transactional
    public Cart closeCart(String cartNo, CartOwnershipService.CartScope scope) {
        Cart cart = cartRepository.findByCartNo(cartNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Cart not found: " + cartNo));
        ownershipService.assertAccess(cart, scope);
        if ("Closed".equals(cart.getCartStatus())) {
            return cart;
        }
        cart.setCartStatus("Closed");
        Cart saved = cartRepository.save(cart);
        eventPublisher.publishCartUpdated(cartNo, "closed");
        return saved;
    }

    private BigDecimal requireLinePrice(CartItem item, String defaultCurrency) {
        String raw = item.getUnitPriceAmount();
        if (raw == null || raw.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Missing price for line: " + item.getLineId());
        }
        BigDecimal price;
        try {
            price = new BigDecimal(raw);
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Invalid price for line: " + item.getLineId());
        }
        if (price.signum() < 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Negative price is not allowed for line: " + item.getLineId());
        }
        if (item.getUnitPriceCurrency() == null || item.getUnitPriceCurrency().isBlank()) {
            item.setUnitPriceCurrency(defaultCurrency);
        } else if (defaultCurrency != null && !item.getUnitPriceCurrency().equalsIgnoreCase(defaultCurrency)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Line currency does not match cart currency for line: " + item.getLineId());
        }
        return price;
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            long hash = 0L;
            for (int i = 0; i < value.length(); i++) hash = 31 * hash + value.charAt(i);
            return hash;
        }
    }
}
