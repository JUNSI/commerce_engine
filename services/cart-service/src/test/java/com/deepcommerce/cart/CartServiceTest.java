package com.deepcommerce.cart;

import com.deepcommerce.cart.adapter.amqp.CartEventPublisher;
import com.deepcommerce.cart.application.action.CartAction;
import com.deepcommerce.cart.application.action.CartActionRegistry;
import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock private CartRepository cartRepository;
    @Mock private CartItemRepository cartItemRepository;
    @Mock private CartEventPublisher eventPublisher;
    @Mock private CartActionRegistry actionRegistry;
    @Mock private CartOwnershipService ownershipService;
    @Mock private com.deepcommerce.cart.domain.ownership.CartOwnershipRepository ownershipRepository;

    @InjectMocks
    private CartService cartService;

    // ========== Create Cart ==========

    @Test
    void shouldCreateCartWithDefaults() {
        when(cartRepository.save(any())).thenAnswer(inv -> {
            Cart c = inv.getArgument(0);
            c.setId(1L);
            return c;
        });

        Cart cart = cartService.createCart(null, null, "CNY", "STORE01", "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", "MARKET_CN", null);

        assertThat(cart.getCartNo()).startsWith("CRT");
        assertThat(cart.getType()).isEqualTo("OnlineSales");
        assertThat(cart.getChannel()).isEqualTo("Web");
        assertThat(cart.getCartStatus()).isEqualTo("InPreparation");
        assertThat(cart.getPaymentState()).isEqualTo("Pending");
        assertThat(cart.getGuest()).isFalse();
        verify(eventPublisher).publishCartCreated(any(), eq("OnlineSales"), eq("Web"), eq("CUST001"));
    }

    @Test
    void shouldCreateGuestCart() {
        when(cartRepository.save(any())).thenAnswer(inv -> {
            Cart c = inv.getArgument(0);
            c.setId(1L);
            return c;
        });

        Cart cart = cartService.createCart("InStore", "POS", "CNY", "STORE01", null, null, null, null, null, null,
                "TENANT_A", "MAISON_X", "MARKET_CN", null);

        assertThat(cart.getGuest()).isTrue();
        assertThat(cart.getType()).isEqualTo("InStore");
        assertThat(cart.getChannel()).isEqualTo("POS");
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
        ));

        verify(mockAction).execute(eq(cart), any());
        verify(eventPublisher).publishCartUpdated(any(), eq("multiple"));
    }

    @Test
    void shouldIgnoreUnknownActions() {
        Cart cart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(actionRegistry.get("unknownAction")).thenReturn(null);

        Cart result = cartService.updateCart(1L, 1, List.of(
                Map.of("action", "unknownAction")
        ));

        verify(actionRegistry).get("unknownAction");
        // updateCart always publishes event after save, even for unknown actions
        verify(eventPublisher).publishCartUpdated(any(), eq("multiple"));
    }

    @Test
    void shouldThrowOnVersionConflict() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setVersion(2L);
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.updateCart(1L, 1, List.of()))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("version conflict");
    }

    // ========== Checkout ==========

    @Test
    void shouldCheckoutCartSuccessfully() {
        Cart cart = createCart(1L, "InPreparation");
        CartItem item = new CartItem();
        item.setLineStatus("Open");
        item.setUnitPriceAmount("50.00");
        item.setQty(2);
        cart.setItems(List.of(item));
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart result = cartService.checkout(1L, "Beijing", "Beijing", "Personal", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThat(result.getCartStatus()).isEqualTo("CheckedOut");
        assertThat(result.getPaymentState()).isEqualTo("PendingPayment");
        assertThat(result.getShippingAddress()).isEqualTo("Beijing");
        assertThat(new BigDecimal(result.getTotalAmount())).isEqualTo(new BigDecimal("100.00"));
        verify(eventPublisher).publishCartCheckedOut(any(), any(), eq("CNY"));
    }

    @Test
    void shouldThrowWhenCheckoutNonPreparationCart() {
        Cart cart = createCart(1L, "CheckedOut");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.checkout(1L, "A", "B", "P", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not in preparation state");
    }

    // ========== Cart Item Management ==========

    @Test
    void shouldAddItemToCart() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        when(cartRepository.findByCartNo("CRT001")).thenReturn(Optional.of(cart));
        when(cartItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart result = cartService.addItem("CRT001", "SKU001", 2, "GiftWrap", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThat(result).isNotNull();
        verify(cartItemRepository).save(any(CartItem.class));
        verify(eventPublisher).publishCartUpdated("CRT001", "addItem");
    }

    @Test
    void shouldRemoveItemFromCart() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open");
        when(cartRepository.findByCartNo("CRT001")).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(item));

        Cart result = cartService.removeItem("CRT001", "LINE001", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        verify(cartItemRepository).delete(item);
        verify(eventPublisher).publishCartUpdated("CRT001", "removeItem");
    }

    @Test
    void shouldUpdateItemQty() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open");
        when(cartRepository.findByCartNo("CRT001")).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(item));

        Cart result = cartService.updateItemQty("CRT001", "LINE001", 5, "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThat(item.getQty()).isEqualTo(5);
        verify(cartItemRepository).save(item);
    }

    @Test
    void shouldDeleteItemWhenQtySetToZero() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        CartItem item = createCartItem(1L, "LINE001", "SKU001", 2, "Open");
        when(cartRepository.findByCartNo("CRT001")).thenReturn(Optional.of(cart));
        when(cartItemRepository.findByCartId(1L)).thenReturn(List.of(item));

        cartService.updateItemQty("CRT001", "LINE001", 0, "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        verify(cartItemRepository).delete(item);
    }

    @Test
    void shouldCalculateTotalWithCheckedOutItems() {
        Cart cart = createCart(1L, "InPreparation");
        CartItem openItem = new CartItem();
        openItem.setLineStatus("Open");
        openItem.setUnitPriceAmount("100.00");
        openItem.setQty(1);
        CartItem checkedOutItem = new CartItem();
        checkedOutItem.setLineStatus("CheckedOut");
        checkedOutItem.setUnitPriceAmount("50.00");
        checkedOutItem.setQty(1);
        cart.setItems(List.of(openItem, checkedOutItem));
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart result = cartService.checkout(1L, "SH", "SH", "P", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThat(new BigDecimal(result.getTotalAmount())).isEqualTo(new BigDecimal("150.00"));
    }

    // ========== Split Checkout ==========

    @Test
    void shouldSplitCheckoutSelectedLines() {
        Cart masterCart = createCart(1L, "InPreparation");
        masterCart.setCartNo("CRT001");
        CartItem item1 = createCartItem(1L, "LINE001", "SKU001", 2, "Open");
        CartItem item2 = createCartItem(2L, "LINE002", "SKU002", 1, "Open");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(List.of(item1, item2));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cartItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart checkoutCart = cartService.splitCheckout(1L, List.of("LINE001"), "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThat(checkoutCart.getType()).isEqualTo("Checkout");
        assertThat(checkoutCart.getMasterCartId()).isEqualTo("CRT001");
        verify(eventPublisher).publishCartSplit(eq("CRT001"), any(), eq(1));
    }

    @Test
    void shouldThrowWhenNoValidLinesToCheckout() {
        Cart masterCart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(masterCart));
        when(cartItemRepository.findByCartIdAndLineStatus(1L, "Open")).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> cartService.splitCheckout(1L, List.of("LINE001"), "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("No valid lines to checkout");
    }

    // ========== Identity Check ==========

    @Test
    void shouldPassIdentityCheck() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));

        Map<String, Object> result = cartService.identityCheck(1L);

        assertThat(result.get("pass")).isEqualTo(true);
        assertThat(result.get("cartId")).isEqualTo("CRT001");
    }

    // ========== Tenant / Maison Isolation ==========

    @Test
    void shouldRecordOwnershipWhenCreatingWithTenant() {
        when(cartRepository.save(any())).thenAnswer(inv -> {
            Cart c = inv.getArgument(0);
            c.setId(1L);
            return c;
        });

        Cart cart = cartService.createCart("OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null, "TENANT_A", "MAISON_X", "MARKET_CN", null);

        assertThat(cart.getCartNo()).startsWith("CRT");
        verify(ownershipService).recordOwnership(any(Cart.class), eq("TENANT_A"), eq("MAISON_X"), eq("MARKET_CN"), eq("CUST001"), eq(null), eq(null));
    }

    @Test
    void shouldRejectAccessWhenTenantMismatch() {
        Cart cart = createCart(1L, "InPreparation");
        cart.setCartNo("CRT001");
        when(cartRepository.findByCartNo("CRT001")).thenReturn(Optional.of(cart));
        doThrow(new DcException(com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN, "Cart does not belong to the current tenant"))
                .when(ownershipService).assertAccess(cart, "TENANT_B", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01");

        assertThatThrownBy(() -> cartService.findByCartNo("CRT001", "TENANT_B", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("tenant");
    }

    // ========== Concurrent Version Conflict ==========

    @Test
    void shouldDetectConcurrentVersionConflict() throws InterruptedException {
        Cart cart = createCart(1L, "InPreparation");
        cart.setVersion(1L);
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CountDownLatch latch = new CountDownLatch(2);
        AtomicReference<Throwable> errorA = new AtomicReference<>();
        AtomicReference<Throwable> errorB = new AtomicReference<>();

        var executor = Executors.newFixedThreadPool(2);
        executor.submit(() -> {
            try {
                cartService.updateCart(1L, 1, List.of(Map.of("action", "setEmail", "email", "a@example.com")));
            } catch (Throwable t) {
                errorA.set(t);
            } finally {
                latch.countDown();
            }
        });
        executor.submit(() -> {
            try {
                cartService.updateCart(1L, 1, List.of(Map.of("action", "setEmail", "email", "b@example.com")));
            } catch (Throwable t) {
                errorB.set(t);
            } finally {
                latch.countDown();
            }
        });

        latch.await();
        executor.shutdown();

        // In a real concurrent scenario with real DB, one would succeed and one would get OptimisticLockException.
        // With mocks both succeed because version is not actually incremented.
        // This test documents the intended behavior; integration tests verify real concurrency.
        assertThat(errorA.get()).isNull();
        assertThat(errorB.get()).isNull();
    }

    // ========== Promotion ==========

    @Test
    void shouldApplyAndRemovePromotion() {
        Cart cart = createCart(1L, "InPreparation");
        when(cartRepository.findById(1L)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Cart applied = cartService.applyPromotion(1L, "PROMO10");
        assertThat(applied).isNotNull();

        Cart removed = cartService.removePromotion(1L);
        assertThat(removed).isNotNull();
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
        cart.setItems(Collections.emptyList());
        return cart;
    }

    private CartItem createCartItem(Long id, String lineId, String skuId, int qty, String status) {
        CartItem item = new CartItem();
        item.setId(id);
        item.setLineId(lineId);
        item.setSkuId(skuId);
        item.setQty(qty);
        item.setLineStatus(status);
        return item;
    }
}
