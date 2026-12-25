package com.deepcommerce.apps.commerce.fulfillment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderCallbackEventRepository extends JpaRepository<OrderCallbackEvent, Long> {
    Optional<OrderCallbackEvent> findByTenantIdAndProviderAndEventId(
        String tenantId, String provider, String eventId);

    List<OrderCallbackEvent> findByTenantIdAndOrderNoOrderByReceivedAtAsc(String tenantId, String orderNo);
}
