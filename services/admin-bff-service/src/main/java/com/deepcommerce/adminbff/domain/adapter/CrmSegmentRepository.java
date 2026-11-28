package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CrmSegmentRepository extends JpaRepository<CrmSegment, Long> {
    List<CrmSegment> findByVendorOrderByNameAsc(String vendor);
    Optional<CrmSegment> findByVendorAndSegmentId(String vendor, String segmentId);
    List<CrmSegment> findByVendorAndActiveTrue(String vendor);
}
