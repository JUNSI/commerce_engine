package com.deepcommerce.adapterframework.domain.repository;

import com.deepcommerce.adapterframework.domain.entity.FieldMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FieldMappingRepository extends JpaRepository<FieldMapping, Long> {
    List<FieldMapping> findByAdapterTypeAndVendor(String adapterType, String vendor);
    List<FieldMapping> findByAdapterTypeAndVendorAndActiveTrue(String adapterType, String vendor);
}
