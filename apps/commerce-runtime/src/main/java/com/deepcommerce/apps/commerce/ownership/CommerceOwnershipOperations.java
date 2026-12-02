package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderLineStockReference;
import com.deepcommerce.order.domain.ownership.OrderLineStockSnapshot;
import com.deepcommerce.order.domain.ownership.OrderLineStockSnapshotRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Commerce-owned persistence entry points for transactions with an authorized selling scope. */
@Service
@Profile("commerce-api")
public class CommerceOwnershipOperations {
    private final ObjectProvider<SellingScopeAssignments> assignments;
    private final OrderRepository orders;
    private final OrderOwnershipRepository orderOwnership;
    private final OrderLineStockSnapshotRepository lineStockSnapshots;
    private final CartRepository carts;
    private final CartOwnershipRepository cartOwnership;

    public CommerceOwnershipOperations(ObjectProvider<SellingScopeAssignments> assignments,
            OrderRepository orders, OrderOwnershipRepository orderOwnership,
            OrderLineStockSnapshotRepository lineStockSnapshots,
            CartRepository carts, CartOwnershipRepository cartOwnership) {
        this.assignments = assignments;
        this.orders = orders;
        this.orderOwnership = orderOwnership;
        this.lineStockSnapshots = lineStockSnapshots;
        this.carts = carts;
        this.cartOwnership = cartOwnership;
    }

    @Transactional
    public Order saveNewOrder(TenantId authenticatedTenant, TransactionScope scope, Order order) {
        if (Boolean.TRUE.equals(order.getGuest())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        requireAssignment(authenticatedTenant, scope);
        return persistNewOrder(scope, order, null);
    }

    @Transactional
    public Order saveNewOrderForService(Caller caller, TransactionScope scope, Order order) {
        return saveNewOrder(requireServiceTenant(caller), scope, order);
    }

    @Transactional
    public Order saveNewGuestOrder(Caller caller, TransactionScope scope, Order order) {
        byte[] guestKey = guestKey(caller, scope);
        requireAssignment(caller.tenant(), scope);
        if (order.getCustomerId() != null || order.getCustomerExternalId() != null
                || order.getPreviousOrderNumber() != null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        order.setGuest(true);
        return persistNewOrder(scope, order, guestKey);
    }

    private Order persistNewOrder(TransactionScope scope, Order order, byte[] guestKey) {
        if (order.getId() != null || order.getVersion() != null) {
            throw new IllegalArgumentException("An ownership snapshot can only be written with a new order");
        }
        Order saved = orders.save(order);
        orderOwnership.save(new OrderOwnership(saved.getId(), saved.getOrderNo(), scope, guestKey));
        return saved;
    }

    @Transactional
    public Cart saveNewCart(TenantId authenticatedTenant, TransactionScope scope, Cart cart) {
        if (Boolean.TRUE.equals(cart.getGuest())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        requireAssignment(authenticatedTenant, scope);
        return persistNewCart(scope, cart, null);
    }

    @Transactional
    public Cart saveNewCartForService(Caller caller, TransactionScope scope, Cart cart) {
        return saveNewCart(requireServiceTenant(caller), scope, cart);
    }

    @Transactional
    public Cart saveNewGuestCart(Caller caller, TransactionScope scope, Cart cart) {
        byte[] guestKey = guestKey(caller, scope);
        requireAssignment(caller.tenant(), scope);
        if (cart.getCustomerId() != null || cart.getCustomerExternalId() != null
                || cart.getMasterCartId() != null || cart.getPaymentId() != null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        cart.setGuest(true);
        return persistNewCart(scope, cart, guestKey);
    }

    private Cart persistNewCart(TransactionScope scope, Cart cart, byte[] guestKey) {
        if (cart.getId() != null || cart.getVersion() != null) {
            throw new IllegalArgumentException("An ownership snapshot can only be written with a new cart");
        }
        if (cart.getItems() == null || cart.getItems().stream().anyMatch(item -> item == null
                || item.getId() != null || item.getVersion() != null || item.getCart() != cart)) {
            throw new IllegalArgumentException("Every new cart item must be new and belong to the submitted cart");
        }
        if (guestKey != null && cart.getItems().stream().anyMatch(item -> item.getMasterCartLineId() != null
                || item.getCheckoutCartLineId() != null || item.getStockHoldId() != null)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        Cart saved = carts.save(cart);
        cartOwnership.save(new CartOwnership(saved.getId(), saved.getCartNo(), scope, guestKey));
        return saved;
    }

    @Transactional(readOnly = true)
    public Cart findGuestCart(Caller caller, TransactionScope scope, long cartId) {
        return cartOwnership.findOwnedGuestCart(cartId, scope, guestKey(caller, scope))
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Order findGuestOrder(Caller caller, TransactionScope scope, long orderId) {
        return orderOwnership.findOwnedGuestOrder(orderId, scope, guestKey(caller, scope))
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Order findOrderByNumber(Caller caller, TransactionScope scope, String number) {
        requireTenant(requireServiceTenant(caller), scope);
        return orderOwnership.findOwnedOrderByNumber(number, scope)
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Cart findCartByNumber(Caller caller, TransactionScope scope, String number) {
        requireTenant(requireServiceTenant(caller), scope);
        return cartOwnership.findOwnedCartByNumber(number, scope)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<Order> pageOrders(Caller caller, TransactionScope scope, Pageable page) {
        requireTenant(requireServiceTenant(caller), scope);
        return orderOwnership.pageOwnedOrders(scope, page);
    }

    @Transactional(readOnly = true)
    public Page<Cart> pageCarts(Caller caller, TransactionScope scope, Pageable page) {
        requireTenant(requireServiceTenant(caller), scope);
        return cartOwnership.pageOwnedCarts(scope, page);
    }

    private static TenantId requireServiceTenant(Caller caller) {
        if (caller == null || caller.kind() != Kind.SERVICE) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return caller.tenant();
    }

    private static byte[] guestKey(Caller caller, TransactionScope scope) {
        if (caller == null || caller.kind() != Kind.GUEST || scope == null
                || !scope.tenantId().equals(caller.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        // Store an exact, issuer-qualified identifier without bearer tokens or raw subjects.
        String issuer = caller.issuer();
        String subject = caller.subject();
        ByteBuffer principal = ByteBuffer.allocate(Integer.BYTES
                + (issuer.length() + subject.length()) * Character.BYTES);
        principal.putInt(issuer.length());
        principal.asCharBuffer().put(issuer).put(subject);
        try {
            return MessageDigest.getInstance("SHA-256").digest(principal.array());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required for guest ownership", e);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void pinOrderLineStock(TenantId authenticatedTenant, TransactionScope scope,
            long orderId, long orderItemId, OrderLineStockReference reference) {
        requireAssignment(authenticatedTenant, scope);
        if (orderOwnership.findOwnedOrder(orderId, scope).isEmpty()) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND);
        }
        lineStockSnapshots.save(new OrderLineStockSnapshot(orderItemId, orderId, reference));
    }

    private void requireAssignment(TenantId authenticatedTenant, TransactionScope scope) {
        requireTenant(authenticatedTenant, scope);
        var source = assignments.getIfAvailable();
        if (source == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var activeAssignments = source.activeSnapshot()
                .orElseThrow(() -> new DcException(DcErrorCode.INTERNAL_ERROR, true));
        if (!activeAssignments.contains(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }

    private static void requireTenant(TenantId authenticatedTenant, TransactionScope scope) {
        if (scope == null || !scope.tenantId().equals(authenticatedTenant)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }
}
