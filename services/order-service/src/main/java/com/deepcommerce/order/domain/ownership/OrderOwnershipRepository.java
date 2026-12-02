package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface OrderOwnershipRepository extends Repository<OrderOwnership, Long> {
    String SCOPED_FROM = """
            from Order o, OrderOwnership ownership
            where ownership.orderId = o.id
              and ownership.tenantId = :tenantId
              and ownership.maisonId = :maisonId
              and ownership.marketId = :marketId
              and ownership.sellingLegalEntityId = :sellingLegalEntityId
            """;
    String SCOPED_QUERY = "select o " + SCOPED_FROM;
    String OWNERSHIP_QUERY = SCOPED_QUERY + " and o.id = :orderId";
    String REPORT_QUERY = """
            select new com.deepcommerce.order.domain.ownership.OrderReportRow(
                o.id, ownership.orderNo, o.status, o.channel, o.totalAmount, o.currency, o.createdAt)
            """ + SCOPED_FROM + """
              and o.id > :afterOrderId
              and (:orderNumber is null or ownership.orderNo = :orderNumber)
              and (:status is null or o.status = :status)
              and (:customerId is null or o.customerId = :customerId)
              and (:createdFrom is null or o.createdAt >= :createdFrom)
              and (:createdBefore is null or o.createdAt < :createdBefore)
            order by o.id
            """;

    OrderOwnership save(OrderOwnership ownership);

    default Slice<OrderReportRow> nextReportRows(TransactionScope scope, OrderReportFilter filter, long afterOrderId, Pageable page) {
        return nextReportRows(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), filter.orderNumber(), filter.status(), filter.customerId(),
                filter.createdFrom(), filter.createdBefore(), afterOrderId, page);
    }

    @Query(REPORT_QUERY)
    Slice<OrderReportRow> nextReportRows(@Param("tenantId") String tenantId, @Param("maisonId") String maisonId,
            @Param("marketId") String marketId, @Param("sellingLegalEntityId") String sellingLegalEntityId,
            @Param("orderNumber") String orderNumber, @Param("status") String status, @Param("customerId") Long customerId,
            @Param("createdFrom") Instant createdFrom, @Param("createdBefore") Instant createdBefore,
            @Param("afterOrderId") long afterOrderId, Pageable page);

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
