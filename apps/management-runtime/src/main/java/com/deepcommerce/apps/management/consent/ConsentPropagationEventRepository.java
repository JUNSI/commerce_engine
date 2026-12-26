package com.deepcommerce.apps.management.consent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ConsentPropagationEventRepository extends JpaRepository<ConsentPropagationEvent, Long> {
    List<ConsentPropagationEvent> findByTenantIdAndSubjectOrderByCreatedAtDesc(String tenantId, String subject);
    List<ConsentPropagationEvent> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
