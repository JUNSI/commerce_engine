package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderOwnershipRepository extends Repository<OrderOwnership, Long> {
    OrderOwnership save(OrderOwnership ownership);

    default Optional<Order> findOwnedOrder(long orderId, TransactionScope scope) {
        return findOwnedOrder(orderId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query("""
            select o from Order o, OrderOwnership ownership
            where o.id = :orderId and ownership.orderId = o.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """)
    Optional<Order> findOwnedOrder(@Param("orderId") long orderId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);
}
