package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.ReconciliationRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ReconciliationRecordRepository extends JpaRepository<ReconciliationRecord, Long> {
    Page<ReconciliationRecord> findByTenantIdOrderByCreatedAtDesc(String tenantId, Pageable pageable);
    Page<ReconciliationRecord> findByTenantIdAndStatusOrderByCreatedAtDesc(String tenantId, String status, Pageable pageable);
    Optional<ReconciliationRecord> findByTenantIdAndChannelAndStatementRef(String tenantId, String channel, String statementRef);
}
