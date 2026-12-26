package com.deepcommerce.order.domain.repository;

import com.deepcommerce.order.domain.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByOrderNo(String orderNo);
    Page<Order> findByStatus(String status, Pageable pageable);
    Page<Order> findByCustomerId(Long customerId, Pageable pageable);
    Page<Order> findByCustomerIdAndStatus(Long customerId, String status, Pageable pageable);
    List<Order> findByStatusAndCreatedAtBefore(String status, Instant before);

    Page<Order> findByOrderNoIn(Collection<String> orderNos, Pageable pageable);
    Page<Order> findByOrderNoInAndStatus(Collection<String> orderNos, String status, Pageable pageable);

    @Query(value = "SELECT o FROM Order o, OrderOwnership oo WHERE o.orderNo = oo.orderNo "
        + "AND oo.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR oo.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR oo.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR oo.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR o.status = :status) ORDER BY o.id DESC",
        countQuery = "SELECT COUNT(o) FROM Order o, OrderOwnership oo WHERE o.orderNo = oo.orderNo "
        + "AND oo.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR oo.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR oo.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR oo.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR o.status = :status)")
    Page<Order> findVisible(@Param("tenantId") String tenantId,
                            @Param("maisonId") String maisonId,
                            @Param("marketId") String marketId,
                            @Param("sellingEntityId") String sellingEntityId,
                            @Param("status") String status,
                            Pageable pageable);

    @Query(value = "SELECT o FROM Order o, OrderOwnership oo WHERE o.orderNo = oo.orderNo "
        + "AND oo.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR oo.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR oo.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR oo.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR o.status = :status) "
        + "AND (:search IS NULL OR LOWER(o.orderNo) LIKE :search OR LOWER(o.status) LIKE :search "
        + "OR LOWER(COALESCE(o.channel, '')) LIKE :search OR LOWER(COALESCE(o.boutiqueCode, '')) LIKE :search) "
        + "ORDER BY o.id DESC",
        countQuery = "SELECT COUNT(o) FROM Order o, OrderOwnership oo WHERE o.orderNo = oo.orderNo "
        + "AND oo.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR oo.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR oo.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR oo.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR o.status = :status) "
        + "AND (:search IS NULL OR LOWER(o.orderNo) LIKE :search OR LOWER(o.status) LIKE :search "
        + "OR LOWER(COALESCE(o.channel, '')) LIKE :search OR LOWER(COALESCE(o.boutiqueCode, '')) LIKE :search)")
    Page<Order> searchVisible(@Param("tenantId") String tenantId,
                              @Param("maisonId") String maisonId,
                              @Param("marketId") String marketId,
                              @Param("sellingEntityId") String sellingEntityId,
                              @Param("status") String status,
                              @Param("search") String search,
                              Pageable pageable);

    @Query("SELECT COUNT(o) FROM Order o, OrderOwnership oo WHERE o.orderNo = oo.orderNo "
        + "AND oo.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR oo.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR oo.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR oo.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR o.status = :status) "
        + "AND (:riskDecision IS NULL OR o.riskDecision = :riskDecision)")
    long countVisible(@Param("tenantId") String tenantId,
                      @Param("maisonId") String maisonId,
                      @Param("marketId") String marketId,
                      @Param("sellingEntityId") String sellingEntityId,
                      @Param("status") String status,
                      @Param("riskDecision") String riskDecision);
}
