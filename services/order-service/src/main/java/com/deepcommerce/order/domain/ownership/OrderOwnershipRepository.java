package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderOwnershipRepository extends Repository<OrderOwnership, Long> {
    String OWNERSHIP_QUERY = """
            select o from Order o, OrderOwnership ownership
            where o.id = :orderId and ownership.orderId = o.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """;

    OrderOwnership save(OrderOwnership ownership);

    default Optional<Order> findOwnedOrder(long orderId, TransactionScope scope) {
        return findOwnedOrder(orderId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query(OWNERSHIP_QUERY)
    Optional<Order> findOwnedOrder(@Param("orderId") long orderId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Optional<Order> findOwnedGuestOrder(long orderId, TransactionScope scope, byte[] guestOwnerKey) {
        return findOwnedGuestOrder(orderId, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value(), guestOwnerKey);
    }

    @Query(OWNERSHIP_QUERY + " and ownership.guestOwnerKey = :guestOwnerKey")
    Optional<Order> findOwnedGuestOrder(@Param("orderId") long orderId, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId, @Param("guestOwnerKey") byte[] guestOwnerKey);
}
