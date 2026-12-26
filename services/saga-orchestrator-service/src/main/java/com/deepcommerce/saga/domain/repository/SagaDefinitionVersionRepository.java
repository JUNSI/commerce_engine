package com.deepcommerce.saga.domain.repository;

import com.deepcommerce.saga.domain.SagaDefinitionVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SagaDefinitionVersionRepository extends JpaRepository<SagaDefinitionVersion, Long> {
    List<SagaDefinitionVersion> findBySagaTypeOrderByVersionDesc(String sagaType);

    Optional<SagaDefinitionVersion> findBySagaTypeAndVersion(String sagaType, Integer version);

    Optional<SagaDefinitionVersion> findFirstBySagaTypeOrderByVersionDesc(String sagaType);

    Optional<SagaDefinitionVersion> findFirstBySagaTypeAndStatusOrderByVersionDesc(String sagaType, String status);

    List<SagaDefinitionVersion> findBySagaTypeAndStatusOrderByVersionDesc(String sagaType, String status);

    boolean existsBySagaType(String sagaType);

    @Query("select distinct v.sagaType from SagaDefinitionVersion v")
    List<String> findDistinctSagaTypes();

    @Query("select coalesce(max(v.version), 0) from SagaDefinitionVersion v where v.sagaType = :sagaType")
    Integer findMaxVersion(@Param("sagaType") String sagaType);
}
