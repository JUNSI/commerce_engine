package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FieldMappingRepository extends JpaRepository<FieldMapping, Long> {
    List<FieldMapping> findByAdapterType(String adapterType);
    List<FieldMapping> findByVendor(String vendor);
    List<FieldMapping> findByAdapterTypeAndVendor(String adapterType, String vendor);
    List<FieldMapping> findByActiveTrue();
}
