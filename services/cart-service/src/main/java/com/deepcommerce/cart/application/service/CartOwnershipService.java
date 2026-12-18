package com.deepcommerce.cart.application.service;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Manages cart ownership records for tenant, maison, and market isolation.
 * Default-deny: missing tenant, maison, customer or required sales scope → reject.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartOwnershipService {

    private final CartOwnershipRepository ownershipRepository;

    @Transactional
    public void recordOwnership(Cart cart, String tenantId, String maisonId, String marketId,
                                 String customerId, String sellingEntityId, String sessionId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required for cart ownership");
        }
        if (maisonId == null || maisonId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "maisonId is required for cart ownership");
        }
        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(cart.getId());
        ownership.setTenantId(tenantId);
        ownership.setMaisonId(maisonId);
        ownership.setMarketId(marketId);
        ownership.setCustomerId(parseCustomerId(customerId));
        ownership.setSellingEntityId(sellingEntityId);
        ownership.setSessionId(sessionId);
        ownershipRepository.save(ownership);
        log.info("Recorded ownership for cartId={}, cartNo={}, tenantId={}, maisonId={}, customerId={}",
                cart.getId(), cart.getCartNo(), tenantId, maisonId, customerId);
    }

    /**
     * Validates that the cart belongs to the given scope.
     * Default-deny: missing expectedTenantId → FORBIDDEN.
     * Missing ownership record → NOT_FOUND.
     * Tenant/Maison/Customer/Market/SellingEntity mismatch → FORBIDDEN.
     */
    private Long parseCustomerId(String customerId) {
        if (customerId == null || customerId.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(customerId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void assertAccess(Cart cart, String expectedTenantId, String expectedMaisonId,
                             String expectedCustomerId, String expectedMarketId, String expectedSellingEntityId) {
        if (expectedTenantId == null || expectedTenantId.isBlank()) {
            log.warn("Access denied for cart {}: tenantId is missing", cart.getCartNo());
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if (expectedMaisonId == null || expectedMaisonId.isBlank()) {
            log.warn("Access denied for cart {}: maisonId is missing", cart.getCartNo());
            throw new DcException(DcErrorCode.FORBIDDEN, "Maison scope is required");
        }
        CartOwnership ownership = ownershipRepository.findByCartId(cart.getId())
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "Ownership record not found for cart: " + cart.getCartNo()));

        if (!expectedTenantId.equals(ownership.getTenantId())) {
            log.warn("Tenant mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedTenantId, ownership.getTenantId());
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current tenant");
        }

        if (!expectedMaisonId.equals(ownership.getMaisonId())) {
            log.warn("Maison mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedMaisonId, ownership.getMaisonId());
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current maison");
        }

        if (expectedCustomerId == null || expectedCustomerId.isBlank()) {
            log.warn("Access denied for cart {}: customerId is missing", cart.getCartNo());
            throw new DcException(DcErrorCode.FORBIDDEN, "Customer scope is required");
        }
        Long expectedCust = parseCustomerId(expectedCustomerId);
        Long actualCust = ownership.getCustomerId();
        if (expectedCust != null && !expectedCust.equals(actualCust)) {
            log.warn("Customer mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedCustomerId, actualCust);
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current customer");
        }

        if (expectedMarketId == null || expectedMarketId.isBlank()) {
            log.warn("Access denied for cart {}: marketId is missing", cart.getCartNo());
            throw new DcException(DcErrorCode.FORBIDDEN, "Market scope is required");
        }
        String actualMarketId = ownership.getMarketId();
        if (actualMarketId != null && !expectedMarketId.equals(actualMarketId)) {
            log.warn("Market mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedMarketId, actualMarketId);
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current market");
        }

        if (expectedSellingEntityId == null || expectedSellingEntityId.isBlank()) {
            log.warn("Access denied for cart {}: sellingEntityId is missing", cart.getCartNo());
            throw new DcException(DcErrorCode.FORBIDDEN, "Selling entity scope is required");
        }
        String actualSellingEntityId = ownership.getSellingEntityId();
        if (actualSellingEntityId != null && !expectedSellingEntityId.equals(actualSellingEntityId)) {
            log.warn("SellingEntity mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedSellingEntityId, actualSellingEntityId);
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current selling entity");
        }
    }
}
