package com.deepcommerce.platform.consumer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, Long> {

    boolean existsByTenantIdAndHandlerNameAndEventId(String tenantId, String handlerName, String eventId);
}
