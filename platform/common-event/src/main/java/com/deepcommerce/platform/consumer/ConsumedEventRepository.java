package com.deepcommerce.platform.consumer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, Long> {

    boolean existsByEventId(String eventId);

    long countByOutcome(ConsumedEvent.InboxOutcome outcome);

    @Query("SELECT MIN(e.createdAt) FROM ConsumedEvent e WHERE e.outcome = :outcome")
    Instant findOldestCreatedAtByOutcome(@Param("outcome") ConsumedEvent.InboxOutcome outcome);

    Optional<ConsumedEvent> findByEventIdAndHandlerName(String eventId, String handlerName);

    @Query("SELECT MAX(e.aggregateVersion) FROM ConsumedEvent e " +
           "WHERE e.aggregateSource = :source AND e.aggregateId = :id AND e.handlerName = :handler")
    Long findMaxAggregateVersion(@Param("source") String source,
                                  @Param("id") String id,
                                  @Param("handler") String handler);
}
