package com.deepcommerce.apps.commerce.trace;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TraceEventReferenceRepository extends JpaRepository<TraceEventReference, Long> {
    List<TraceEventReference> findByTenantIdAndReferenceId(String tenantId, String referenceId);
}
