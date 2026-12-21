package com.deepcommerce.apps.commerce.trace;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TraceEventRepository extends JpaRepository<TraceEvent, Long> {
    List<TraceEvent> findByTenantIdAndReferenceIdOrderByOccurredAtAsc(String tenantId, String referenceId);
    List<TraceEvent> findByTenantIdAndTraceIdOrderByOccurredAtAsc(String tenantId, String traceId);
    List<TraceEvent> findByTenantIdOrderByOccurredAtAsc(String tenantId);
    List<TraceEvent> findByTenantIdAndDetailsJsonContainingOrderByOccurredAtAsc(String tenantId, String reference);
}
