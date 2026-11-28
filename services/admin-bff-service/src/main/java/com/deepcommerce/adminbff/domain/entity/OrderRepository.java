package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<OrderEntity, Long> {
    Optional<OrderEntity> findByOrderNo(String orderNo);
    List<OrderEntity> findByStatusOrderByCreatedAtDesc(String status);
    List<OrderEntity> findByRiskDecisionOrderByCreatedAtDesc(String riskDecision);

    @Query("SELECT COUNT(o) FROM OrderEntity o WHERE o.createdAt >= ?1")
    long countByCreatedAtAfter(LocalDateTime since);

    @Query("SELECT COALESCE(AVG(o.totalAmount), 0) FROM OrderEntity o WHERE o.createdAt >= ?1")
    java.math.BigDecimal avgTotalAmountSince(LocalDateTime since);
}
