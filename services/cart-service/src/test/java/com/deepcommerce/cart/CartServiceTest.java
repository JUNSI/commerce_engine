package com.deepcommerce.cart;

import com.deepcommerce.cart.adapter.amqp.CartEventPublisher;
import com.deepcommerce.cart.application.action.CartAction;
import com.deepcommerce.cart.application.action.CartActionRegistry;
import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.entity.CartLineLink;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartLineLinkRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock private CartRepository cartRepository;
    @Mock private CartItemRepository cartItemRepository;
    @Mock private CartLineLinkRepository cartLineLinkRepository;
    @Mock private CartEventPublisher eventPublisher;
    @Mock private CartActionRegistry actionRegistry;
    @Mock private CartOwnershipService ownershipService;

    @InjectMocks
    private CartService cartService;

    private CartOwnershipService.CartScope scope;
    private CartOwnershipService.CartScope guestScope;

    @BeforeEach
    void setUp() {
        scope = new CartOwnershipService.CartScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", "CUST001", null);
        guestScope = new CartOwnershipService.CartScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", null, "session-1");
    }

    // ========== Create Cart ==========

    @Test
    void shouldCreateCartWithDefaults() {
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart cart = cartService.createCart(null, null, "CNY", "STORE01", "CUST001", null, null, null, null, null, scope);

        assertThat(cart.getCartNo()).startsWith("CRT");
        assertThat(cart.getType()).isEqualTo("OnlineSales");
        assertThat(cart.getChannel()).isEqualTo("Web");
        assertThat(cart.getCartStatus()).isEqualTo("InPreparation");
        assertThat(cart.getPaymentState()).isEqualTo("Pending");
        assertThat(cart.getGuest()).isFalse();
        verify(ownershipService).recordOwnership(cart, scope);
        verify(eventPublisher).publishCartCreated(any(), eq("OnlineSales"), eq("Web"), eq("CUST001"));
    }

    @Test
    void shouldCreateGuestCart() {
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart cart = cartService.createCart("InStore", "POS", "CNY", "STORE01", null, null, null, null, null, null, guestScope);

        assertThat(cart.getGuest()).isTrue();
        assertThat(cart.getType()).isEqualTo("InStore");
        assertThat(cart.getChannel()).isEqualTo("POS");
        verify(ownershipService).recordOwnership(cart, guestScope);
    }

    // ========== Update Cart with Actions ==========

    @Test
    void shouldUpdateCartWithActions() {
        Cart cart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CartAction mockAction = mock(CartAction.class);
        when(actionRegistry.get("addLineItem")).thenReturn(mockAction);

        Cart result = cartService.updateCart(1L, 1, List.of(
                Map.of("action", "addLineItem", "skuId", "SKU001", "qty", 2)
        ), scope);

        verify(mockAction).execute(eq(cart), any());
        verify(eventPublisher).publishCartUpdated(any(), eq("multiple"));
        assertThat(result).isSameAs(cart);
    }

    @Test
    void shouldRejectUnknownActions() {
        Cart cart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(actionRegistry.get("unknownAction")).thenReturn(null);

        assertThatThrownBy(() -> cartService.updateCart(1L, 1, List.of(Map.of("action", "unknownAction")), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Unsupported cart action");
        verify(cartRepository, never()).save(any());
        verify(eventPublisher, never()).publishCartUpdated(any(), any());
    }

    @Test
    void shouldThrowOnVersionConflict() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setVersion(2L);
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.updateCart(1L, 1, List.of(), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("version conflict");
    }

    // ========== Checkout ==========

    @Test
    void shouldCheckoutCartSuccessfully() {
        Cart cart = createCart(1L, "InPreparation");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open", "50.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(item));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart result = cartService.checkout(1L, "Beijing", "Beijing", "Personal", scope);

        assertThat(result.getCartStatus()).isEqualTo("CheckedOut");
        assertThat(result.getPaymentState()).isEqualTo("PendingPayment");
        assertThat(result.getShippingAddress()).isEqualTo("Beijing");
        assertThat(new BigDecimal(result.getTotalAmount())).isEqualTo(new BigDecimal("100.00"));
        verify(eventPublisher).publishCartCheckedOut(any(), any(), eq("CNY"));
    }

    @Test
    void shouldThrowWhenCheckoutNonPreparationCart() {
        Cart cart = createCart(1L, "CheckedOut");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.checkout(1L, "A", "B", "P", scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not in preparation state");
    }

    @Test
    void shouldCalculateTotalWithOnlyOpenItems() {
        Cart cart = createCart(1L, "InPreparation");
        CartItem openItem = createCartItem(1L, "LINE001", "SKU001", 1, "Open", "100.00");
        CartItem checkedOutItem = createCartItem(2L, "LINE002", "SKU002", 1, "CheckedOut", "50.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(openItem, checkedOutItem));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart result = cartService.checkout(1L, "SH", "SH", "P", scope);

        // Checked-out lines belong to their checkout cart and must not be charged twice.
        assertThat(new BigDecimal(result.getTotalAmount())).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void shouldRejectCheckoutWhenAllLinesAlreadyCheckedOut() {
        Cart cart = createCart(1L, "InPreparation");
        CartItem checkedOutItem = createCartItem(2L, "LINE002", "SKU002", 1, "CheckedOut", "50.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(checkedOutItem));

        assertThatThrownBy(() -> cartService.checkout(1L, "SH", "SH", "P", scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("no open lines");
    }

    // ========== Split Checkout ==========

    @Test
    void shouldSplitCheckoutSelectedLinesWithBidirectionalReferences() {
        Cart masterCart = createCart(1L, "InPreparation");
        masterCart.setCartNo("CRT001");
        CartItem item1 = createCartItem(1L, "LINE001", "SKU001", 2, "Open", "10.00");
        item1.setVasServices("{\"giftWrap\":true}");
        item1.setPriceBreakdown("{\"base\":\"10.00\"}");
        CartItem item2 = createCartItem(2L, "LINE002", "SKU002", 1, "Open", "20.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item1, item2));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cartItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cartLineLinkRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart checkoutCart = cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 1, 0L)), scope);

        assertThat(checkoutCart.getType()).isEqualTo("Checkout");
        assertThat(checkoutCart.getMasterCartId()).isEqualTo("CRT001");
        assertThat(checkoutCart.getTotalAmount()).isEqualTo("10.00");
        assertThat(checkoutCart.getItems()).hasSize(1);
        CartItem splitItem = checkoutCart.getItems().get(0);
        assertThat(splitItem.getSkuId()).isEqualTo("SKU001");
        assertThat(splitItem.getQty()).isEqualTo(1);
        assertThat(splitItem.getVasServices()).isEqualTo("{\"giftWrap\":true}");
        assertThat(splitItem.getPriceBreakdown()).isEqualTo("{\"base\":\"10.00\"}");
        assertThat(splitItem.getMasterCartLineId()).isEqualTo("LINE001");
        assertThat(splitItem.getLineId()).isNotEqualTo("LINE001");
        // master quantity reduced and points to the new checkout line
        assertThat(item1.getQty()).isEqualTo(1);
        assertThat(item1.getLineStatus()).isEqualTo("Open");
        assertThat(item1.getCheckoutCartLineId()).isEqualTo(splitItem.getLineId());
        ArgumentCaptor<List<CartLineLink>> linksCaptor = ArgumentCaptor.forClass(List.class);
        verify(cartLineLinkRepository).saveAll(linksCaptor.capture());
        CartLineLink link = linksCaptor.getValue().get(0);
        assertThat(link.getMasterCartId()).isEqualTo("CRT001");
        assertThat(link.getMasterLineId()).isEqualTo("LINE001");
        assertThat(link.getCheckoutCartId()).isEqualTo(checkoutCart.getCartNo());
        assertThat(link.getCheckoutLineId()).isEqualTo(splitItem.getLineId());
        assertThat(link.getQty()).isEqualTo(1);
        verify(eventPublisher).publishCartSplit(eq("CRT001"), any(), eq(1));
    }

    @Test
    void shouldMarkFullyCheckedOutMasterLine() {
        Cart masterCart = createCart(1L, "InPreparation");
        masterCart.setCartNo("CRT002");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open", "10.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cartItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cartLineLinkRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart checkoutCart = cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 2)), scope);

        assertThat(item.getLineStatus()).isEqualTo("CheckedOut");
        assertThat(checkoutCart.getTotalAmount()).isEqualTo("20.00");
    }

    @Test
    void shouldThrowWhenNoValidLinesToCheckout() {
        Cart masterCart = createCart(1L, "InPreparation");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 1)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("does not belong to the master cart");
    }

    @Test
    void shouldRejectMissingPriceOnSplit() {
        Cart masterCart = createCart(1L, "InPreparation");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open", null);
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item));

        assertThatThrownBy(() -> cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 1)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Missing price");
        verify(cartRepository, never()).save(any());
        verify(cartLineLinkRepository, never()).saveAll(any());
    }

    @Test
    void shouldRejectQuantityExceedingAvailable() {
        Cart masterCart = createCart(1L, "InPreparation");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 1, "Open", "10.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item));

        assertThatThrownBy(() -> cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 2)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("exceeds available quantity");
        assertThat(item.getQty()).isEqualTo(1);
    }

    @Test
    void shouldRejectDuplicateOrUnknownSplitLines() {
        Cart masterCart = createCart(1L, "InPreparation");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open", "10.00");
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));

        assertThatThrownBy(() -> cartService.splitCheckout(1L, List.of(
            new CartService.SplitLine("LINE001", 1), new CartService.SplitLine("LINE001", 1)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Duplicate checkout line");

        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item));
        assertThatThrownBy(() -> cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("UNKNOWN", 1)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("does not belong to the master cart");
    }

    @Test
    void shouldRejectStaleLineVersionOnSplit() {
        Cart masterCart = createCart(1L, "InPreparation");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open", "10.00");
        item.setVersion(3L);
        when(cartRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item));

        assertThatThrownBy(() -> cartService.splitCheckout(1L,
            List.of(new CartService.SplitLine("LINE001", 1, 2L)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Line version conflict");
    }

    // ========== Identity Check ==========

    @Test
    void shouldPassIdentityCheck() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        cart.setGuest(false);
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        Map<String, Object> result = cartService.identityCheck(1L, scope);

        assertThat(result.get("pass")).isEqualTo(true);
        assertThat(result.get("cartId")).isEqualTo("CRT001");
    }

    @Test
    void shouldRejectIdentityCheckForGuest() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setGuest(true);
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.identityCheck(1L, guestScope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Guest identity check");
    }

    // ========== Promotion (must not fake success) ==========

    @Test
    void shouldRejectUnimplementedPromotionActions() {
        Cart cart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.applyPromotion(1L, "PROMO10", scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Promotion validation is not integrated");
        assertThatThrownBy(() -> cartService.removePromotion(1L, scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Promotion integration is not available");
    }

    @Test
    void shouldScopeCartListingToOwner() {
        var pageable = org.springframework.data.domain.PageRequest.of(0, 10);
        when(cartRepository.findAllByScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01",
            null, "session-1", pageable)).thenReturn(org.springframework.data.domain.Page.empty());

        cartService.findAll(guestScope, pageable);

        verify(cartRepository).findAllByScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01",
            null, "session-1", pageable);
    }

    // ========== Helpers ==========

    private Cart createCart(Long id, String status) {
        Cart cart = new Cart();
        cart.setId(id);
        cart.setCartNo("CRT" + id);
        cart.setCartStatus(status);
        cart.setPaymentState("Pending");
        cart.setCurrency("CNY");
        cart.setChannel("Web");
        cart.setType("OnlineSales");
        cart.setVersion(1L);
        cart.setItems(new java.util.ArrayList<>());
        return cart;
    }

    private CartItem createCartItem(Long id, String lineId, String skuId, int qty, String status) {
        return createCartItem(id, lineId, skuId, qty, status, "10.00");
    }

    private CartItem createCartItem(Long id, String lineId, String skuId, int qty, String status, String price) {
        CartItem item = new CartItem();
        item.setId(id);
        item.setLineId(lineId);
        item.setSkuId(skuId);
        item.setQty(qty);
        item.setLineStatus(status);
        item.setUnitPriceAmount(price);
        item.setUnitPriceCurrency("CNY");
        item.setVersion(0L);
        return item;
    }
}
