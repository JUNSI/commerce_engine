package com.deepcommerce.cart;

import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H2-based integration tests for cart lifecycle and tenant isolation.
 * Default-deny: missing tenant or maison → reject.
 */
@SpringBootTest
@ActiveProfiles("test")
class CartIntegrationTest {

    @Autowired private CartService cartService;
    @Autowired private CartOwnershipService ownershipService;
    @Autowired private CartOwnershipRepository ownershipRepository;

    @Test
    void shouldCreateCartAndRecordOwnership() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", "MARKET_CN");

        assertThat(cart.getCartNo()).startsWith("CRT");
        assertThat(cart.getCartStatus()).isEqualTo("InPreparation");

        CartOwnership ownership = ownershipRepository.findByCartId(cart.getId()).orElseThrow();
        assertThat(ownership.getTenantId()).isEqualTo("TENANT_A");
        assertThat(ownership.getMaisonId()).isEqualTo("MAISON_X");
        assertThat(ownership.getMarketId()).isEqualTo("MARKET_CN");
    }

    @Test
    void shouldAddUpdateRemoveItems() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        // Add item
        cartService.addItem(cart.getCartNo(), "SKU001", 2, "GiftWrap", "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");
        List<CartItem> items = cartService.findItemsByCartId(cart.getId());
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getSkuId()).isEqualTo("SKU001");
        assertThat(items.get(0).getQty()).isEqualTo(2);

        // Update qty
        String lineId = items.get(0).getLineId();
        cartService.updateItemQty(cart.getCartNo(), lineId, 5, "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");
        items = cartService.findItemsByCartId(cart.getId());
        assertThat(items.get(0).getQty()).isEqualTo(5);

        // Remove item
        cartService.removeItem(cart.getCartNo(), lineId, "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");
        items = cartService.findItemsByCartId(cart.getId());
        assertThat(items).isEmpty();
    }

    @Test
    void shouldCheckoutCartWithItems() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        cartService.addItem(cart.getCartNo(), "SKU001", 2, null, "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");
        List<CartItem> items = cartService.findItemsByCartId(cart.getId());
        items.get(0).setUnitPriceAmount("100.00");
        // Note: item price is set directly in DB for this test; in production it comes from catalog

        Cart checkedOut = cartService.checkout(cart.getId(), "Beijing", "Beijing", "Personal", "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");

        assertThat(checkedOut.getCartStatus()).isEqualTo("CheckedOut");
        assertThat(checkedOut.getPaymentState()).isEqualTo("PendingPayment");
    }

    @Test
    void shouldRejectCheckoutForNonPreparationCart() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);
        cartService.checkout(cart.getId(), "A", "B", "P", "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");

        assertThatThrownBy(() -> cartService.checkout(cart.getId(), "A", "B", "P", "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not in preparation state");
    }

    @Test
    void shouldEnforceTenantIsolationOnRead() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        // Same tenant should succeed
        Cart found = cartService.findByCartNo(cart.getCartNo(), "TENANT_A", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01");
        assertThat(found.getCartNo()).isEqualTo(cart.getCartNo());

        // Different tenant should fail
        assertThatThrownBy(() -> cartService.findByCartNo(cart.getCartNo(), "TENANT_B", "MAISON_X", cart.getCustomerId(), "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("tenant");
    }

    @Test
    void shouldEnforceMaisonIsolation() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        assertThatThrownBy(() -> cartService.findByCartNo(cart.getCartNo(), "TENANT_A", "MAISON_Y", cart.getCustomerId(), "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("maison");
    }

    @Test
    void shouldRejectMissingMaison() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        // Missing maison should be rejected (default-deny)
        assertThatThrownBy(() -> cartService.findByCartNo(cart.getCartNo(), "TENANT_A", null, cart.getCustomerId(), "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Maison scope is required");
    }

    @Test
    void shouldRejectDifferentCustomerInSameTenantAndMaison() {
        Cart cart = cartService.createCart(
                "OnlineSales", "Web", "CNY", "STORE01",
                "CUST001", null, null, null, null, null,
                "TENANT_A", "MAISON_X", null);

        // Same tenant and maison but different customer should fail
        assertThatThrownBy(() -> cartService.findByCartNo(cart.getCartNo(), "TENANT_A", "MAISON_X", "CUST002", "MARKET_CN", "SELLER_01"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("customer");
    }
}
