package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.Cart;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cart c WHERE c.id = :id")
    Optional<Cart> findByIdForUpdate(@Param("id") Long id);

    @Query("""
        SELECT c FROM Cart c
        JOIN com.deepcommerce.cart.domain.ownership.CartOwnership o ON c.id = o.cartId
        WHERE o.tenantId = :tenantId AND o.maisonId = :maisonId
        AND o.marketId = :marketId
        AND o.sellingEntityId = :sellingEntityId
        AND (
            (:customerId IS NOT NULL AND o.customerId = :customerId)
            OR (:customerId IS NULL AND o.customerId IS NULL AND o.sessionId = :sessionId)
        )
        """)
    Page<Cart> findAllByScope(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
                              @Param("marketId") String marketId, @Param("sellingEntityId") String sellingEntityId,
                              @Param("customerId") Long customerId, @Param("sessionId") String sessionId,
                              Pageable pageable);
}
