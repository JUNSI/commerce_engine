package com.deepcommerce.saga.domain.repository;

import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SagaDefinitionRepository extends JpaRepository<SagaDefinitionEntity, Long> {
    Optional<SagaDefinitionEntity> findBySagaType(String sagaType);
    List<SagaDefinitionEntity> findByActiveTrue();
    boolean existsBySagaType(String sagaType);
}
