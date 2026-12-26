package com.deepcommerce.adminbff.domain.privacy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrivacyLegalHoldRepository extends JpaRepository<PrivacyLegalHold, Long> {
    List<PrivacyLegalHold> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(String tenantId, String customerId);
    List<PrivacyLegalHold> findByTenantIdAndCustomerIdAndStatus(String tenantId, String customerId, String status);
}
