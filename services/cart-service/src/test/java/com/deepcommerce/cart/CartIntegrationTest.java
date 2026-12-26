package com.deepcommerce.cart;

import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.entity.CartLineLink;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartLineLinkRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H2 integration tests for P0-11 / VS-06: ownership isolation, split checkout lineage,
 * line version / quantity concurrency, failure atomicity, missing price rejection and
 * preservation of guest/registered buyer inputs.
 */
@SpringBootTest
@ActiveProfiles("test")
class CartIntegrationTest {

    @Autowired private CartService cartService;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private CartLineLinkRepository cartLineLinkRepository;
    @Autowired private CartOwnershipRepository cartOwnershipRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;

    private CartOwnershipService.CartScope scope;
    private CartOwnershipService.CartScope guestScope;

    @BeforeEach
    void clean() {
        cartLineLinkRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartOwnershipRepository.deleteAll();
        cartRepository.deleteAll();
        outboxEventRepository.deleteAll();
        scope = new CartOwnershipService.CartScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", "CUST001", null);
        guestScope = new CartOwnershipService.CartScope("TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", null, "guest-session-1");
    }

    @Test
    void shouldPreserveRegisteredBuyerInputsAndBidirectionalLineage() {
        Cart master = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            "CUST001", null, "BQ-001", "REP-9", null, "GIFT", scope);
        master = cartService.updateCart(master.getId(), master.getVersion().intValue(), List.of(
            Map.of("action", "addLineItem", "skuId", "SKU001", "qty", 3,
                "unitPriceAmount", "100.00", "unitPriceCurrency", "CNY",
                "lineServices", "GIFT_WRAP", "priceBreakdown", "{\"base\":\"100.00\"}"),
            Map.of("action", "addLineItem", "skuId", "SKU002", "qty", 1,
                "unitPriceAmount", "50.00", "unitPriceCurrency", "CNY"),
            Map.of("action", "setShippingAddress", "address", "Shanghai Road 1"),
            Map.of("action", "setBillingAddress", "address", "Shanghai Road 2")
        ), scope);

        List<CartItem> lines = cartService.findItemsByCartId(master.getId(), scope);
        assertThat(lines).hasSize(2);
        CartItem line1 = lines.stream().filter(i -> "SKU001".equals(i.getSkuId())).findFirst().orElseThrow();
        assertThat(line1.getVasServices()).contains("GIFT_WRAP");

        Cart checkout = cartService.splitCheckout(master.getId(),
            List.of(new CartService.SplitLine(line1.getLineId(), 1, line1.getVersion())), scope);

        assertThat(checkout.getType()).isEqualTo("Checkout");
        assertThat(checkout.getChannel()).isEqualTo("Web");
        assertThat(checkout.getStore()).isEqualTo("STORE_SH");
        assertThat(checkout.getCustomerId()).isEqualTo("CUST001");
        assertThat(checkout.getMasterCartId()).isEqualTo(master.getCartNo());
        assertThat(checkout.getShippingAddress()).isEqualTo("Shanghai Road 1");
        assertThat(checkout.getBillingAddress()).isEqualTo("Shanghai Road 2");
        assertThat(checkout.getTotalAmount()).isEqualTo("100.00");

        List<CartItem> checkoutLines = cartItemRepository.findByCartId(checkout.getId());
        assertThat(checkoutLines).hasSize(1);
        CartItem checkoutLine = checkoutLines.get(0);
        assertThat(checkoutLine.getSkuId()).isEqualTo("SKU001");
        assertThat(checkoutLine.getQty()).isEqualTo(1);
        assertThat(checkoutLine.getVasServices()).contains("GIFT_WRAP");
        assertThat(checkoutLine.getPriceBreakdown()).contains("100.00");
        assertThat(checkoutLine.getMasterCartLineId()).isEqualTo(line1.getLineId());
        assertThat(checkoutLine.getLineId()).isNotEqualTo(line1.getLineId());

        CartItem remaining = cartItemRepository.findByCartId(master.getId()).stream()
            .filter(i -> "SKU001".equals(i.getSkuId())).findFirst().orElseThrow();
        assertThat(remaining.getQty()).isEqualTo(2);
        assertThat(remaining.getLineStatus()).isEqualTo("Open");
        assertThat(remaining.getCheckoutCartLineId()).isEqualTo(checkoutLine.getLineId());

        List<CartLineLink> links = cartService.findLineLinks(checkout.getId(), scope);
        assertThat(links).hasSize(1);
        assertThat(links.get(0).getMasterCartId()).isEqualTo(master.getCartNo());
        assertThat(links.get(0).getMasterLineId()).isEqualTo(line1.getLineId());
        assertThat(links.get(0).getCheckoutLineId()).isEqualTo(checkoutLine.getLineId());
        assertThat(links.get(0).getQty()).isEqualTo(1);

        // Master cart view can also trace back to links.
        assertThat(cartService.findLineLinks(master.getId(), scope)).hasSize(1);

        CartOwnership checkoutOwnership = cartOwnershipRepository.findByCartId(checkout.getId()).orElseThrow();
        assertThat(checkoutOwnership.getTenantId()).isEqualTo("TENANT_A");
        assertThat(checkoutOwnership.getMaisonId()).isEqualTo("MAISON_X");
        assertThat(checkoutOwnership.getSellingEntityId()).isEqualTo("SELLER_01");
        assertThat(checkoutOwnership.getCustomerId()).isNotNull();
    }

    @Test
    void shouldRollbackWholeSplitWhenAnyLineMissingPrice() {
        Cart master = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            "CUST001", null, null, null, null, null, scope);
        master = cartService.updateCart(master.getId(), master.getVersion().intValue(), List.of(
            Map.of("action", "addLineItem", "skuId", "SKU_OK", "qty", 2,
                "unitPriceAmount", "10.00", "unitPriceCurrency", "CNY"),
            Map.of("action", "addLineItem", "skuId", "SKU_NO_PRICE", "qty", 1)
        ), scope);
        List<CartItem> lines = cartService.findItemsByCartId(master.getId(), scope);
        CartItem ok = lines.stream().filter(i -> "SKU_OK".equals(i.getSkuId())).findFirst().orElseThrow();
        CartItem noPrice = lines.stream().filter(i -> "SKU_NO_PRICE".equals(i.getSkuId())).findFirst().orElseThrow();

        long cartsBefore = cartRepository.count();
        final Long masterId = master.getId();
        assertThatThrownBy(() -> cartService.splitCheckout(masterId, List.of(
            new CartService.SplitLine(ok.getLineId(), 1),
            new CartService.SplitLine(noPrice.getLineId(), 1)), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Missing price");

        assertThat(cartRepository.count()).isEqualTo(cartsBefore);
        assertThat(cartLineLinkRepository.count()).isZero();
        assertThat(cartItemRepository.findByCartIdAndLineStatus(master.getId(), "Open"))
            .extracting(CartItem::getQty)
            .containsExactlyInAnyOrder(2, 1);
    }

    @Test
    void shouldEnforceOwnershipIsolationAcrossTenantMaisonCustomerAndGuestSession() {
        Cart cart = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            "CUST001", null, null, null, null, null, scope);

        CartOwnershipService.CartScope otherTenant = new CartOwnershipService.CartScope(
            "TENANT_B", "MAISON_X", "MARKET_CN", "SELLER_01", "CUST001", null);
        CartOwnershipService.CartScope otherMaison = new CartOwnershipService.CartScope(
            "TENANT_A", "MAISON_Y", "MARKET_CN", "SELLER_01", "CUST001", null);
        CartOwnershipService.CartScope otherCustomer = new CartOwnershipService.CartScope(
            "TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", "CUST002", null);
        CartOwnershipService.CartScope otherEntity = new CartOwnershipService.CartScope(
            "TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_02", "CUST001", null);

        assertThatThrownBy(() -> cartService.findById(cart.getId(), otherTenant))
            .isInstanceOf(DcException.class).hasMessageContaining("tenant");
        assertThatThrownBy(() -> cartService.findById(cart.getId(), otherMaison))
            .isInstanceOf(DcException.class).hasMessageContaining("maison");
        assertThatThrownBy(() -> cartService.findById(cart.getId(), otherCustomer))
            .isInstanceOf(DcException.class).hasMessageContaining("customer");
        assertThatThrownBy(() -> cartService.findById(cart.getId(), otherEntity))
            .isInstanceOf(DcException.class).hasMessageContaining("selling entity");

        Cart guestCart = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            null, null, null, null, null, null, guestScope);
        assertThat(guestCart.getGuest()).isTrue();
        CartOwnershipService.CartScope wrongGuest = new CartOwnershipService.CartScope(
            "TENANT_A", "MAISON_X", "MARKET_CN", "SELLER_01", null, "other-session");
        assertThatThrownBy(() -> cartService.findById(guestCart.getId(), wrongGuest))
            .isInstanceOf(DcException.class).hasMessageContaining("session");

        // Scoped listing does not leak carts to another owner.
        assertThat(cartService.findAll(otherCustomer, org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements())
            .isZero();
        assertThat(cartService.findAll(scope, org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements())
            .isEqualTo(1);
    }

    @Test
    void shouldAllowOnlyOneConcurrentSplitForSameMasterLine() throws Exception {
        Cart master = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            "CUST001", null, null, null, null, null, scope);
        master = cartService.updateCart(master.getId(), master.getVersion().intValue(), List.of(
            Map.of("action", "addLineItem", "skuId", "SKU001", "qty", 3,
                "unitPriceAmount", "20.00", "unitPriceCurrency", "CNY")
        ), scope);
        CartItem line = cartService.findItemsByCartId(master.getId(), scope).get(0);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            Long cartId = master.getId();
            String lineId = line.getLineId();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    try {
                        cartService.splitCheckout(cartId,
                            List.of(new CartService.SplitLine(lineId, 2)), scope);
                        return true;
                    } catch (DcException e) {
                        return false;
                    }
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            int successes = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(15, TimeUnit.SECONDS)) successes++;
            }
            assertThat(successes).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        CartItem remaining = cartItemRepository.findByCartId(master.getId()).get(0);
        assertThat(remaining.getQty()).isEqualTo(1);
        assertThat(remaining.getLineStatus()).isEqualTo("Open");
        List<Cart> checkouts = cartRepository.findAll().stream()
            .filter(c -> "Checkout".equals(c.getType())).toList();
        assertThat(checkouts).hasSize(1);
        assertThat(cartLineLinkRepository.count()).isEqualTo(1);
        List<CartItem> checkoutItems = cartItemRepository.findByCartId(checkouts.get(0).getId());
        assertThat(checkoutItems).hasSize(1);
        assertThat(checkoutItems.get(0).getQty()).isEqualTo(2);
    }

    @Test
    void shouldRejectUnknownAndUnimplementedActionsWithoutMutatingCart() {
        Cart cart = cartService.createCart("OnlineSales", "Web", "CNY", "STORE_SH",
            "CUST001", null, null, null, null, null, scope);
        int version = cart.getVersion().intValue();

        assertThatThrownBy(() -> cartService.updateCart(cart.getId(), version,
            List.of(Map.of("action", "addDiscountCode", "code", "PROMO10")), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Promotion validation is not integrated");
        assertThatThrownBy(() -> cartService.updateCart(cart.getId(), version,
            List.of(Map.of("action", "setShippingMethod", "shippingMethod", "EXPRESS")), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Shipping fee calculation is not integrated");
        assertThatThrownBy(() -> cartService.updateCart(cart.getId(), version,
            List.of(Map.of("action", "unknownAction")), scope))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Unsupported cart action");

        assertThat(cartRepository.findById(cart.getId()).orElseThrow().getVersion())
            .isEqualTo(cart.getVersion());
        assertThat(outboxEventRepository.count()).isEqualTo(1); // only creation event
    }
}
