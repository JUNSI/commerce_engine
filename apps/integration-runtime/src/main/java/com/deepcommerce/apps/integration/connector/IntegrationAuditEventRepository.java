package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface IntegrationAuditEventRepository extends JpaRepository<IntegrationAuditEvent, Long> {
    List<IntegrationAuditEvent> findTop200ByOrderByIdDesc();
}
