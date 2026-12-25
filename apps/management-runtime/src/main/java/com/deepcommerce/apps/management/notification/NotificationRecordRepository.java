package com.deepcommerce.apps.management.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRecordRepository extends JpaRepository<NotificationRecord, Long> {

    Page<NotificationRecord> findByTenantId(String tenantId, Pageable pageable);

    Page<NotificationRecord> findAllBy(Pageable pageable);

    java.util.List<NotificationRecord> findByTenantIdAndStatusOrderByCreatedAtDesc(String tenantId, String status);

    long countByTenantIdAndStatus(String tenantId, String status);
}
