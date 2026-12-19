package com.deepcommerce.apps.commerce.continuity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ContinuityPendingRequestRepository extends JpaRepository<ContinuityPendingRequest, Long> {
    Optional<ContinuityPendingRequest> findByTenantIdAndRequestNo(String tenantId, String requestNo);
    Optional<ContinuityPendingRequest> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    List<ContinuityPendingRequest> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
