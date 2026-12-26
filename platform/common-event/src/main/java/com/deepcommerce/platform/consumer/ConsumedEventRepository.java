package com.deepcommerce.platform.consumer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, Long> {

    Optional<ConsumedEvent> findByTenantIdAndHandlerNameAndEventId(String tenant, String handler, String eventId);
}
