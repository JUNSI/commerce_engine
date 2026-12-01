package com.deepcommerce.apps.commerce.ownership;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
        requireAssignment(authenticatedTenant, scope);
        if (order.getId() != null || order.getVersion() != null) {
            throw new IllegalArgumentException("An ownership snapshot can only be written with a new order");
        }
        Order saved = orders.save(order);
        orderOwnership.save(new OrderOwnership(saved.getId(), scope));
        return saved;
    }

    @Transactional
    public Cart saveNewCart(TenantId authenticatedTenant, TransactionScope scope, Cart cart) {
        requireAssignment(authenticatedTenant, scope);
        if (cart.getId() != null || cart.getVersion() != null) {
            throw new IllegalArgumentException("An ownership snapshot can only be written with a new cart");
        }
        if (cart.getItems() == null || cart.getItems().stream().anyMatch(item -> item == null
                || item.getId() != null || item.getVersion() != null || item.getCart() != cart)) {
            throw new IllegalArgumentException("Every new cart item must be new and belong to the submitted cart");
        }
        Cart saved = carts.save(cart);
        cartOwnership.save(new CartOwnership(saved.getId(), scope));
        return saved;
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
        if (scope == null || !scope.tenantId().equals(authenticatedTenant)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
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
}
