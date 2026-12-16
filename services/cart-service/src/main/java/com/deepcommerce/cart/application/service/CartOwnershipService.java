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
 * Phase 1 (v2.0): records ownership at creation time; validates on read/write.
 * Phase 2 (future): enforce at database query level.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CartOwnershipService {

    private final CartOwnershipRepository ownershipRepository;

    @Transactional
    public void recordOwnership(Cart cart, String tenantId, String maisonId, String marketId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "tenantId is required for cart ownership");
        }
        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(cart.getId());
        ownership.setTenantId(tenantId);
        ownership.setMaisonId(maisonId);
        ownership.setMarketId(marketId);
        ownershipRepository.save(ownership);
        log.info("Recorded ownership for cartId={}, cartNo={}, tenantId={}, maisonId={}",
                cart.getId(), cart.getCartNo(), tenantId, maisonId);
    }

    @Transactional(readOnly = true)
    public Optional<CartOwnership> findByCartId(Long cartId) {
        return ownershipRepository.findByCartId(cartId);
    }

    /**
     * Validates that the cart belongs to the given tenant and (optionally) maison.
     * Throws DcException(FORBIDDEN) if tenant mismatch; throws DcException(NOT_FOUND) if ownership missing.
     */
    public void assertAccess(Cart cart, String expectedTenantId, String expectedMaisonId) {
        if (expectedTenantId == null) {
            return; // enforcement disabled when tenant is not provided
        }
        CartOwnership ownership = ownershipRepository.findByCartId(cart.getId())
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "Ownership record not found for cart: " + cart.getCartNo()));

        if (!expectedTenantId.equals(ownership.getTenantId())) {
            log.warn("Tenant mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedTenantId, ownership.getTenantId());
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current tenant");
        }

        if (expectedMaisonId != null && !expectedMaisonId.isBlank()
                && !expectedMaisonId.equals(ownership.getMaisonId())) {
            log.warn("Maison mismatch for cart {}: expected={}, actual={}",
                    cart.getCartNo(), expectedMaisonId, ownership.getMaisonId());
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current maison");
        }
    }
}
