package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OmsSyncRecordRepository extends JpaRepository<OmsSyncRecord, Long> {
    List<OmsSyncRecord> findTop20ByVendorOrderByCreatedAtDesc(String vendor);

    long countByVendorAndStatus(String vendor, String status);

    List<OmsSyncRecord> findByVendorAndStatusOrderByCreatedAtDesc(String vendor, String status);

    List<OmsSyncRecord> findByVendor(String vendor);
}
