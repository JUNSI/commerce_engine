package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdapterInterfaceRepository extends JpaRepository<AdapterInterface, Long> {
    List<AdapterInterface> findByAdapterVendor(String adapterVendor);
    List<AdapterInterface> findByAdapterVendorAndStatus(String adapterVendor, String status);
}
