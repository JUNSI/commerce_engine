package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import jakarta.persistence.EntityManager;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceOwnershipOperations {

    private final EntityManager entityManager;
    private final OrderOwnershipRepository orderOwnershipRepository;
    private final CartOwnershipRepository cartOwnershipRepository;

    @Transactional
    public OrderOwnership saveNewOrder(Long orderId, String orderNo, String tenantId,
                                        CommerceIdentityVerifier.Caller caller) {
        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderId(orderId);
        ownership.setOrderNo(orderNo);
        ownership.setTenantId(tenantId);
        return orderOwnershipRepository.save(ownership);
    }

    @Transactional
    public OrderOwnership saveNewOrderForService(Long orderId, String orderNo, String tenantId) {
        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderId(orderId);
        ownership.setOrderNo(orderNo);
        ownership.setTenantId(tenantId);
        return orderOwnershipRepository.save(ownership);
    }

    @Transactional
    public OrderOwnership saveNewGuestOrder(Long orderId, String orderNo, String tenantId,
                                             String guestKey) {
        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderId(orderId);
        ownership.setOrderNo(orderNo);
        ownership.setTenantId(tenantId);
        return orderOwnershipRepository.save(ownership);
    }

    @Transactional
    public CartOwnership saveNewCart(Long cartId, String tenantId,
                                      CommerceIdentityVerifier.Caller caller) {
        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(cartId);
        ownership.setTenantId(tenantId);
        return cartOwnershipRepository.save(ownership);
    }

    @Transactional
    public CartOwnership saveNewCartForService(Long cartId, String tenantId) {
        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(cartId);
        ownership.setTenantId(tenantId);
        return cartOwnershipRepository.save(ownership);
    }

    @Transactional
    public CartOwnership saveNewGuestCart(Long cartId, String tenantId, String guestKey) {
        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(cartId);
        ownership.setTenantId(tenantId);
        return cartOwnershipRepository.save(ownership);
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

    public String guestKey(String issuer, String subject) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String raw = issuer + ":" + subject;
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public void requireAssignment(OrderOwnership ownership, CommerceIdentityVerifier.Caller caller) {
        if (!ownership.getTenantId().equals(caller.tenant())) {
            throw new IllegalArgumentException("Order does not belong to caller tenant");
        }
    }

    public void requireTenant(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new IllegalArgumentException("Tenant mismatch: expected=" + expected + ", actual=" + actual);
        }
    }
}
