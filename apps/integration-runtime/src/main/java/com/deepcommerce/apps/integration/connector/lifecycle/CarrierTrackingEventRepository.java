package com.deepcommerce.apps.integration.connector.lifecycle;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CarrierTrackingEventRepository extends JpaRepository<CarrierTrackingEvent, Long> {
    Optional<CarrierTrackingEvent> findByTenantIdAndProviderAndEventId(String tenantId, String provider, String eventId);
    List<CarrierTrackingEvent> findByTenantIdOrderByReceivedAtDesc(String tenantId);
    List<CarrierTrackingEvent> findByTenantIdAndTrackingNoOrderByReceivedAtAsc(String tenantId, String trackingNo);
    List<CarrierTrackingEvent> findByTenantIdAndAnomalyTrueOrderByReceivedAtDesc(String tenantId);
}
