package com.deepcommerce.cart.domain.ownership;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CartOwnershipRepository extends Repository<CartOwnership, Long> {
    String SCOPED_QUERY = """
            select cart from Cart cart, CartOwnership ownership
            where ownership.cartId = cart.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """;
    String OWNERSHIP_QUERY = SCOPED_QUERY + " and cart.id = :cartId";

    CartOwnership save(CartOwnership ownership);

    default Optional<Cart> findOwnedCartByNumber(String number, TransactionScope scope) {
        return findOwnedCartByNumber(number, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query(SCOPED_QUERY + " and ownership.cartNo = :number")
    Optional<Cart> findOwnedCartByNumber(@Param("number") String number, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Page<Cart> pageOwnedCarts(TransactionScope scope, Pageable page) {
        return pageOwnedCarts(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), page);
    }

    @Query(SCOPED_QUERY)
    Page<Cart> pageOwnedCarts(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
            @Param("marketId") String marketId, @Param("sellingLegalEntityId") String sellingLegalEntityId, Pageable page);

    default Optional<Cart> findOwnedCart(long cartId, TransactionScope scope) {
        return findOwnedCart(cartId, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
    }

    @Query(OWNERSHIP_QUERY)
    Optional<Cart> findOwnedCart(@Param("cartId") long cartId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Optional<Cart> findOwnedGuestCart(long cartId, TransactionScope scope, byte[] guestOwnerKey) {
        return findOwnedGuestCart(cartId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value(), guestOwnerKey);
    }

    @Query(OWNERSHIP_QUERY + " and ownership.guestOwnerKey = :guestOwnerKey")
    Optional<Cart> findOwnedGuestCart(@Param("cartId") long cartId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId, @Param("guestOwnerKey") byte[] guestOwnerKey);
}
