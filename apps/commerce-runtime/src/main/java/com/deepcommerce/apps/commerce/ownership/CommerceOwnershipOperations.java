package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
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
    Optional<OrderOwnership> findOrderByNumber(TransactionScope granted, String number) {
        return orderOwnershipRepository.findByOrderNo(number, checked(granted));
    }

    @Transactional(readOnly = true)
    Optional<CartOwnership> findCartById(TransactionScope granted, Long cartId) {
        return cartOwnershipRepository.findByCartId(cartId, checked(granted));
    }

    @Transactional(readOnly = true)
    Page<OrderOwnership> pageOrders(TransactionScope granted, Pageable page) {
        return orderOwnershipRepository.pageOwned(checked(granted), checkedPage(page));
    }

    @Transactional(readOnly = true)
    Page<CartOwnership> pageCarts(TransactionScope granted, Pageable page) {
        return cartOwnershipRepository.pageOwned(checked(granted), checkedPage(page));
    }

    private static Pageable checkedPage(Pageable page) {
        if (page == null || page.isUnpaged() || page.getSort().isSorted()) {
            throw new IllegalArgumentException("Expected a bounded page in ownership ID order");
        }
        return page;
    }

    private static TransactionScope checked(TransactionScope scope) {
        if (scope == null || !valid(scope.getTenantId()) || !valid(scope.getMaisonId())
                || !valid(scope.getMarketId()) || !valid(scope.getSellingEntityId())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return scope;
    }

    private static boolean valid(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && !value.equals("*")
                && value.codePointCount(0, value.length()) <= 64 && value.codePoints().noneMatch(Character::isISOControl);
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
