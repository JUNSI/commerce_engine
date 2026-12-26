package com.deepcommerce.adminbff.domain.privacy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrivacyErasureRecordRepository extends JpaRepository<PrivacyErasureRecord, Long> {
    List<PrivacyErasureRecord> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(String tenantId, String customerId);
    List<PrivacyErasureRecord> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
