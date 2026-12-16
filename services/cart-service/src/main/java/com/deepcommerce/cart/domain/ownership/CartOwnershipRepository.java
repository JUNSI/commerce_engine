package com.deepcommerce.cart.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CartOwnershipRepository extends Repository<CartOwnership, Long> {
    // Keep the indexed tenant predicate. Exact comparisons also reject case,
    // accent and trailing-space aliases under inherited MySQL collations.
    String OWNED = """
             FROM cart_ownership
             WHERE tenant_id = :#{#scope.tenantId}
               AND CAST(tenant_id AS BINARY) = CAST(:#{#scope.tenantId} AS BINARY)
               AND CAST(maison_id AS BINARY) = CAST(:#{#scope.maisonId} AS BINARY)
               AND CAST(market_id AS BINARY) = CAST(:#{#scope.marketId} AS BINARY)
               AND CAST(selling_entity_id AS BINARY) = CAST(:#{#scope.sellingEntityId} AS BINARY)
            """;

    CartOwnership save(CartOwnership ownership);

    @Query(value = "SELECT *" + OWNED + " AND cart_id = :cartId",
            nativeQuery = true)
    Optional<CartOwnership> findByCartId(@Param("cartId") Long cartId,
            @Param("scope") TransactionScope scope);

    @Query(value = "SELECT *" + OWNED + " ORDER BY id",
            countQuery = "SELECT COUNT(*)" + OWNED, nativeQuery = true)
    Page<CartOwnership> pageOwned(@Param("scope") TransactionScope scope, Pageable page);
}
