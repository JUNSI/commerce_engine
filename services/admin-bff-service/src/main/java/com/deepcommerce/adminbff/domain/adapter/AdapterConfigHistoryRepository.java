package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdapterConfigHistoryRepository extends JpaRepository<AdapterConfigHistory, Long> {
    List<AdapterConfigHistory> findByAdapterVendorOrderByChangedAtDesc(String adapterVendor);
}
