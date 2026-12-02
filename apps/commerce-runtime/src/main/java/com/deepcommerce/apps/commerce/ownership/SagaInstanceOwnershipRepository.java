package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.saga.domain.SagaInstance;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

interface SagaInstanceOwnershipRepository extends Repository<SagaInstanceOwnership, Long> {
    String SCOPED_INSTANCES = """
            select instance from SagaInstance instance, SagaInstanceOwnership ownership
            where instance.id = ownership.instanceId
              and ownership.tenantId = :#{#scope.tenantId().value()}
              and ownership.maisonId = :#{#scope.maisonId().value()}
              and ownership.marketId = :#{#scope.marketId().value()}
              and ownership.sellingLegalEntityId = :#{#scope.sellingLegalEntityId().value()}
            """;

    SagaInstanceOwnership save(SagaInstanceOwnership ownership);

    @Query(SCOPED_INSTANCES + " and instance.id = :instanceId")
    Optional<SagaInstance> findOwnedInstance(@Param("scope") TransactionScope scope,
            @Param("instanceId") long instanceId);

    @Query(SCOPED_INSTANCES)
    Page<SagaInstance> pageOwnedInstances(@Param("scope") TransactionScope scope, Pageable page);
}
