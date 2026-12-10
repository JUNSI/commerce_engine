package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CrmSyncRecordRepository extends JpaRepository<CrmSyncRecord, Long> {
    List<CrmSyncRecord> findByVendorOrderByCreatedAtDesc(String vendor);
    List<CrmSyncRecord> findByVendorAndStatusOrderByCreatedAtDesc(String vendor, String status);
    List<CrmSyncRecord> findByCustomerIdOrderByCreatedAtDesc(String customerId);
    List<CrmSyncRecord> findBySkuOrderByCreatedAtDesc(String sku);
    List<CrmSyncRecord> findTop20ByVendorOrderByCreatedAtDesc(String vendor);
    long countByVendorAndStatus(String vendor, String status);
}
