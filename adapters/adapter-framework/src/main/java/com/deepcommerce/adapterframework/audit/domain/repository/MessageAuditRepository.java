package com.deepcommerce.adapterframework.audit.domain.repository;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface MessageAuditRepository extends JpaRepository<MessageAudit, Long> {

    List<MessageAudit> findByVendorAndBizKey(String vendor, String bizKey);

    List<MessageAudit> findByTenantIdAndVendorAndBizKey(String tenantId, String vendor, String bizKey);

    List<MessageAudit> findByVendorAndDirectionAndCreatedAtAfter(String vendor, String direction, LocalDateTime since);

    List<MessageAudit> findByTenantIdAndVendorAndDirectionAndCreatedAtAfter(
            String tenantId, String vendor, String direction, LocalDateTime since);

    @Modifying
    @Query("DELETE FROM MessageAudit m WHERE m.createdAt < ?1")
    int deleteOlderThan(LocalDateTime cutoff);
}
