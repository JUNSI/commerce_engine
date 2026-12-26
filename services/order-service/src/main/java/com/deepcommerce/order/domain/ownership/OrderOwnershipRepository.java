package com.deepcommerce.order.domain.ownership;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OrderOwnershipRepository extends JpaRepository<OrderOwnership, Long> {
    Optional<OrderOwnership> findByOrderId(Long orderId);
    Optional<OrderOwnership> findByOrderNo(String orderNo);

    @Query("SELECT o.orderNo FROM OrderOwnership o WHERE o.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR o.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR o.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR o.sellingEntityId = :sellingEntityId)")
    List<String> findVisibleOrderNos(@Param("tenantId") String tenantId,
                                     @Param("maisonId") String maisonId,
                                     @Param("marketId") String marketId,
                                     @Param("sellingEntityId") String sellingEntityId);
}
