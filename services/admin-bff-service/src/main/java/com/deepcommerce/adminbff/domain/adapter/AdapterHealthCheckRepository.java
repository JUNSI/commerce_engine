package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdapterHealthCheckRepository extends JpaRepository<AdapterHealthCheck, Long> {
    List<AdapterHealthCheck> findTop30ByAdapterVendorOrderByCheckedAtDesc(String adapterVendor);
}
