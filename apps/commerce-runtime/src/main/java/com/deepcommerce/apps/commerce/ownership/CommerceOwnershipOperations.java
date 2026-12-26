package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadAccess;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteAccess;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class CommerceOwnershipOperations {
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;
    private final ObjectProvider<SellingScopeAssignments> assignments;

    private static OwnershipSelection verified(ReadAccess access, ReadOperation expected) {
        if (access == null || access.operation() != expected) throw denied();
        var caller = access.caller();
        return new OwnershipSelection(caller.tenant(), caller.kind(), caller.issuer(), caller.subject(), access.scopes());
    }

    @Transactional(readOnly = true)
    public Optional<OrderOwnership> order(ReadAccess access, String number) {
        return findOrderByNumber(verified(access, ReadOperation.ORDER_READ), number);
    }

    @Transactional(readOnly = true)
    public Optional<CartOwnership> cart(ReadAccess access, Long cartId) {
        return findCartById(verified(access, ReadOperation.CART_READ), cartId);
    }

    @Transactional(readOnly = true)
    public Page<OrderOwnership> orders(ReadAccess access, Pageable page) {
        return pageOrders(verified(access, ReadOperation.ORDER_READ), page);
    }

    @Transactional(readOnly = true)
    public Page<CartOwnership> carts(ReadAccess access, Pageable page) {
        return pageCarts(verified(access, ReadOperation.CART_READ), page);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveNewOrder(long orderId, String orderNo, WriteAccess access, TransactionScope target) {
        if (orderId <= 0 || orderNo == null || orderNo.isBlank() || !orderNo.equals(orderNo.strip())
                || orderNo.codePointCount(0, orderNo.length()) > 64) throw denied();
        byte[] key = requireCreation(access, WriteOperation.ORDER_WRITE, target);
        var scope = access.scope();
        jdbc.update("""
                INSERT INTO order_ownership
                (order_id, order_no, tenant_id, maison_id, market_id, selling_entity_id, principal_key)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, orderId, orderNo, scope.getTenantId(), scope.getMaisonId(),
                scope.getMarketId(), scope.getSellingEntityId(), key);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveNewCart(long cartId, WriteAccess access, TransactionScope target) {
        if (cartId <= 0) throw denied();
        byte[] key = requireCreation(access, WriteOperation.CART_WRITE, target);
        var scope = access.scope();
        Long customer = access.customerId().isPresent() ? access.customerId().getAsLong() : null;
        jdbc.update("""
                INSERT INTO cart_ownership
                (cart_id, customer_id, tenant_id, maison_id, market_id, selling_entity_id, principal_key)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, cartId, customer, scope.getTenantId(), scope.getMaisonId(),
                scope.getMarketId(), scope.getSellingEntityId(), key);
    }

    /** Derive an exact customer key for a checkout using the active selling assignments. */
    public byte[] requireCheckoutCustomer(WriteAccess access, WriteOperation operation) {
        if (access == null || access.caller().kind() != Kind.CUSTOMER || access.customerId().isEmpty()
                || (operation != WriteOperation.CART_WRITE && operation != WriteOperation.ORDER_WRITE)) throw denied();
        return requireCreation(access, operation, access.scope());
    }

    private byte[] requireCreation(WriteAccess access, WriteOperation operation, TransactionScope target) {
        if (access == null || target == null) throw denied();
        access.require(operation, target);
        var source = assignments.getIfUnique();
        if (source == null) throw denied();
        var snapshot = source.activeSnapshot().orElseThrow(CommerceOwnershipOperations::denied);
        if (!snapshot.contains(access.scope())) throw denied();
        var caller = access.caller();
        return caller.kind() == Kind.SERVICE ? null
                : PrincipalKey.digest(caller.kind(), caller.issuer(), caller.subject());
    }

    private static DcException denied() {
        return new DcException(DcErrorCode.FORBIDDEN);
    }

    // Internal persistence boundary only. Callers must obtain the full tuple
    // from a verified grant before lookup. A tenant alone is never sufficient.
    @Transactional(readOnly = true)
    Optional<OrderOwnership> findOrderByNumber(OwnershipSelection granted, String number) {
        return required(granted).detail(entityManager, OrderOwnership.class, number);
    }

    @Transactional(readOnly = true)
    Optional<CartOwnership> findCartById(OwnershipSelection granted, Long cartId) {
        return required(granted).detail(entityManager, CartOwnership.class, cartId);
    }

    @Transactional(readOnly = true)
    Page<OrderOwnership> pageOrders(OwnershipSelection granted, Pageable page) {
        return required(granted).page(entityManager, OrderOwnership.class, page);
    }

    @Transactional(readOnly = true)
    Page<CartOwnership> pageCarts(OwnershipSelection granted, Pageable page) {
        return required(granted).page(entityManager, CartOwnership.class, page);
    }

    private static OwnershipSelection required(OwnershipSelection granted) {
        if (granted == null) throw new DcException(DcErrorCode.FORBIDDEN);
        return granted;
    }
}
