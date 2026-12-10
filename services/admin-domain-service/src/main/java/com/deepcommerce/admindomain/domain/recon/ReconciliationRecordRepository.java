package com.deepcommerce.admindomain.domain.recon;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ReconciliationRecordRepository extends JpaRepository<ReconciliationRecord, Long> {
    Optional<ReconciliationRecord> findByReconciliationNo(String reconciliationNo);
    Page<ReconciliationRecord> findByStatus(String status, Pageable pageable);
}
