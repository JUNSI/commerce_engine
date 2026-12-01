package com.deepcommerce.cart.domain.ownership;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CartOwnershipRepository extends Repository<CartOwnership, Long> {
    CartOwnership save(CartOwnership ownership);

    default Optional<Cart> findOwnedCart(long cartId, TransactionScope scope) {
        return findOwnedCart(cartId, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
    }

    @Query("""
            select cart from Cart cart, CartOwnership ownership
            where cart.id = :cartId and ownership.cartId = cart.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """)
    Optional<Cart> findOwnedCart(@Param("cartId") long cartId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);
}
