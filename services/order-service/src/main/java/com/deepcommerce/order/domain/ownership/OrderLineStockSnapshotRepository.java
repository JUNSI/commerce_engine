package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderLineStockSnapshotRepository extends Repository<OrderLineStockSnapshot, Long> {
    OrderLineStockSnapshot save(OrderLineStockSnapshot snapshot);

    default Optional<OrderLineStockReference> findStockReference(long orderItemId, TransactionScope scope) {
        return findByOwnedOrder(orderItemId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value()).map(OrderLineStockSnapshot::reference);
    }

    @Query("""
            select line from OrderLineStockSnapshot line, OrderOwnership ownership
            where line.orderItemId = :orderItemId and line.orderId = ownership.orderId
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """)
    Optional<OrderLineStockSnapshot> findByOwnedOrder(@Param("orderItemId") long orderItemId,
            @Param("tenantId") String tenantId, @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);
}
