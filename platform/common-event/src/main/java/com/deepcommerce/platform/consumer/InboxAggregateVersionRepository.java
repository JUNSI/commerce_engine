package com.deepcommerce.platform.consumer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;

@Repository
public interface InboxAggregateVersionRepository extends JpaRepository<InboxAggregateVersion, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM InboxAggregateVersion v WHERE v.tenantId = :tenantId AND v.consumerName = :consumerName AND v.aggregateSource = :aggregateSource AND v.aggregateId = :aggregateId")
    Optional<InboxAggregateVersion> findAndLock(
        @Param("tenantId") String tenantId,
        @Param("consumerName") String consumerName,
        @Param("aggregateSource") String aggregateSource,
        @Param("aggregateId") String aggregateId
    );

    Optional<InboxAggregateVersion> findByTenantIdAndConsumerNameAndAggregateSourceAndAggregateId(
        String tenantId, String consumerName, String aggregateSource, String aggregateId
    );
}
