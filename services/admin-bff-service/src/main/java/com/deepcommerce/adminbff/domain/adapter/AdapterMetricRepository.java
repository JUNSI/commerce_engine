package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdapterMetricRepository extends JpaRepository<AdapterMetric, Long> {
    List<AdapterMetric> findByAdapterVendorOrderByWindowStartDesc(String adapterVendor);
    List<AdapterMetric> findTop24ByAdapterVendorOrderByWindowStartDesc(String adapterVendor);
}
