package com.deepcommerce.apps.integration.connector.lifecycle;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FapiaoRequestRepository extends JpaRepository<FapiaoRequest, Long> {
    Optional<FapiaoRequest> findByRequestNo(String requestNo);
    List<FapiaoRequest> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<FapiaoRequest> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);
    Optional<FapiaoRequest> findFirstByTenantIdAndOrderNoAndStatusInOrderByCreatedAtDesc(
        String tenantId, String orderNo, List<String> statuses);
}
