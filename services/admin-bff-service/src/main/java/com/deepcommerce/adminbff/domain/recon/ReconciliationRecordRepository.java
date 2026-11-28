package com.deepcommerce.adminbff.domain.recon;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReconciliationRecordRepository extends JpaRepository<ReconciliationRecord, Long> {
    List<ReconciliationRecord> findByStatusOrderByCreatedAtDesc(String status);
    List<ReconciliationRecord> findByOrderByCreatedAtDesc();
    long countByStatus(String status);
}
