package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CallLogRepository extends JpaRepository<CallLog, Long> {
    List<CallLog> findTop50ByOrderByCreatedAtDesc();
    List<CallLog> findByAdapterVendorOrderByCreatedAtDesc(String adapterVendor);
}
