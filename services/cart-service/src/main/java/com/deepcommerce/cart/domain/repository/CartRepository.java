package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.Cart;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {
    Optional<Cart> findByCartNo(String cartNo);
    Page<Cart> findByTypeAndChannel(String type, String channel, Pageable pageable);
    Page<Cart> findByCustomerId(String customerId, Pageable pageable);
    Page<Cart> findByPaymentState(String paymentState, Pageable pageable);
    Page<Cart> findByMasterCartId(String masterCartId, Pageable pageable);

    @Query("""
        SELECT c FROM Cart c
        JOIN com.deepcommerce.cart.domain.ownership.CartOwnership o ON c.id = o.cartId
        WHERE o.tenantId = :tenantId AND o.maisonId = :maisonId
        AND (:marketId IS NULL OR o.marketId = :marketId)
        AND (:sellingEntityId IS NULL OR o.sellingEntityId = :sellingEntityId)
        AND (:customerId IS NULL OR o.customerId = :customerId)
        """)
    Page<Cart> findAllByScope(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
                               @Param("marketId") String marketId, @Param("sellingEntityId") String sellingEntityId,
                               @Param("customerId") Long customerId, Pageable pageable);
}
