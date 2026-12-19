package com.deepcommerce.apps.commerce.acceptance;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRiskDecisionRepository extends JpaRepository<OrderRiskDecision, Long> {
    Optional<OrderRiskDecision> findFirstByTenantIdAndOrderNoOrderByIdDesc(String tenantId, String orderNo);
    List<OrderRiskDecision> findByTenantIdAndOrderNoOrderByIdAsc(String tenantId, String orderNo);
}
