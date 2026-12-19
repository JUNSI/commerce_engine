package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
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
    public OrderOwnership saveNewOrder(Long orderId, String orderNo, com.deepcommerce.platform.ownership.TransactionScope scope) {
        if (scope == null || !scope.isValid()) {
            throw new IllegalArgumentException("A valid transaction scope is required");
        }
        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderId(orderId);
        ownership.setOrderNo(orderNo);
        ownership.setTenantId(scope.getTenantId());
        ownership.setMaisonId(scope.getMaisonId());
        ownership.setMarketId(scope.getMarketId());
        ownership.setSellingEntityId(scope.getSellingEntityId());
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

    @Transactional(readOnly = true)
    public Optional<OrderOwnership> findOrderByNumber(String orderNo) {
        return orderOwnershipRepository.findByOrderNo(orderNo);
    }

    @Transactional(readOnly = true)
    public Optional<CartOwnership> findCartById(Long cartId) {
        return cartOwnershipRepository.findByCartId(cartId);
    }

    @Transactional(readOnly = true)
    public Page<OrderOwnership> pageOrders(String tenantId, Pageable pageable) {
        return orderOwnershipRepository.findAll(pageable);
    }

    @Transactional(readOnly = true)
    public Page<CartOwnership> pageCarts(String tenantId, Pageable pageable) {
        return cartOwnershipRepository.findAll(pageable);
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
