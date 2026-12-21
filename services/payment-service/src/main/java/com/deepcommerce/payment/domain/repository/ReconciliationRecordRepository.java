package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.ReconciliationRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ReconciliationRecordRepository extends JpaRepository<ReconciliationRecord, Long> {
    Page<ReconciliationRecord> findByTenantIdOrderByCreatedAtDesc(String tenantId, Pageable pageable);
    Page<ReconciliationRecord> findByTenantIdAndStatusOrderByCreatedAtDesc(String tenantId, String status, Pageable pageable);
    Optional<ReconciliationRecord> findByTenantIdAndChannelAndStatementRef(String tenantId, String channel, String statementRef);

    @Query("select r from ReconciliationRecord r where r.tenantId = :tenantId "
        + "and (:status is null or upper(r.status) = :status) "
        + "and (:search is null or lower(r.reconciliationNo) like :search "
        + "or lower(coalesce(r.orderNo, '')) like :search "
        + "or lower(coalesce(r.paymentNo, '')) like :search "
        + "or lower(coalesce(r.refundNo, '')) like :search "
        + "or lower(coalesce(r.statementRef, '')) like :search) "
        + "order by r.createdAt desc")
    Page<ReconciliationRecord> searchByTenant(@Param("tenantId") String tenantId,
                                               @Param("status") String status,
                                               @Param("search") String search,
                                               Pageable pageable);
}
