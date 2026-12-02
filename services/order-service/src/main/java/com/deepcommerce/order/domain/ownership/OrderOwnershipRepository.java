package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderOwnershipRepository extends Repository<OrderOwnership, Long> {
    String SCOPED_QUERY = """
            select o from Order o, OrderOwnership ownership
            where ownership.orderId = o.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """;
    String OWNERSHIP_QUERY = SCOPED_QUERY + " and o.id = :orderId";

    OrderOwnership save(OrderOwnership ownership);

    default Optional<Order> findOwnedOrderByNumber(String number, TransactionScope scope) {
        return findOwnedOrderByNumber(number, scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    @Query(SCOPED_QUERY + " and ownership.orderNo = :number")
    Optional<Order> findOwnedOrderByNumber(@Param("number") String number, @Param("tenantId") String tenantId,
            @Param("maisonId") String maisonId, @Param("marketId") String marketId,
            @Param("sellingLegalEntityId") String sellingLegalEntityId);

    default Page<Order> pageOwnedOrders(TransactionScope scope, Pageable page) {
        return pageOwnedOrders(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), page);
    }

    @Query(SCOPED_QUERY)
    Page<Order> pageOwnedOrders(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
            @Param("marketId") String marketId, @Param("sellingLegalEntityId") String sellingLegalEntityId, Pageable page);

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
