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

@Slf4j
@Service
@RequiredArgsConstructor
public class CartOwnershipService {

    public record CartScope(String tenantId, String maisonId, String marketId, String sellingEntityId,
                            String customerId, String sessionId) {
        public CartScope {
            if (tenantId == null || tenantId.isBlank()) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
            }
            if (maisonId == null || maisonId.isBlank()) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Maison scope is required");
            }
            if (marketId == null || marketId.isBlank()) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Market scope is required");
            }
            if (sellingEntityId == null || sellingEntityId.isBlank()) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Selling entity scope is required");
            }
            if ((customerId == null || customerId.isBlank()) && (sessionId == null || sessionId.isBlank())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Customer or guest session scope is required");
            }
        }
    }

    private final CartOwnershipRepository ownershipRepository;

    @Transactional
    public CartOwnership recordOwnership(Cart cart, CartScope scope) {
        if (cart.getId() == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, "Cart must be persisted before ownership is recorded");
        }
        CartOwnership ownership = ownershipRepository.findByCartId(cart.getId()).orElseGet(CartOwnership::new);
        ownership.setCartId(cart.getId());
        ownership.setTenantId(scope.tenantId());
        ownership.setMaisonId(scope.maisonId());
        ownership.setMarketId(scope.marketId());
        ownership.setSellingEntityId(scope.sellingEntityId());
        ownership.setCustomerId(parseCustomerId(scope.customerId()));
        ownership.setSessionId(scope.sessionId());
        return ownershipRepository.save(ownership);
    }

    public void assertAccess(Cart cart, CartScope caller) {
        if (cart == null || cart.getId() == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Cart not found");
        }
        CartOwnership ownership = ownershipRepository.findByCartId(cart.getId())
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                        "Ownership record not found for cart: " + cart.getCartNo()));
        if (!caller.tenantId().equals(ownership.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current tenant");
        }
        if (!caller.maisonId().equals(ownership.getMaisonId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current maison");
        }
        if (!caller.marketId().equals(ownership.getMarketId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current market");
        }
        if (!caller.sellingEntityId().equals(ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current selling entity");
        }
        boolean guestCart = Boolean.TRUE.equals(cart.getGuest());
        if (guestCart) {
            if (ownership.getCustomerId() != null || ownership.getSessionId() == null
                || caller.sessionId() == null || !ownership.getSessionId().equals(caller.sessionId())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Guest cart does not belong to the current session");
            }
        } else {
            Long callerCustomer = parseCustomerId(caller.customerId());
            if (callerCustomer == null || ownership.getCustomerId() == null
                || !callerCustomer.equals(ownership.getCustomerId())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Cart does not belong to the current customer");
            }
        }
    }

    private Long parseCustomerId(String customerId) {
        if (customerId == null || customerId.isBlank()) return null;
        String trimmed = customerId.trim();
        if (trimmed.startsWith("CUST") || trimmed.contains("-")) {
            // Opaque/long customer identifiers are hashed into a stable numeric projection.
            long hash = 0L;
            for (int i = 0; i < trimmed.length(); i++) {
                hash = 31 * hash + trimmed.charAt(i);
            }
            return hash;
        }
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException e) {
            long hash = 0L;
            for (int i = 0; i < trimmed.length(); i++) {
                hash = 31 * hash + trimmed.charAt(i);
            }
            return hash;
        }
    }
}
