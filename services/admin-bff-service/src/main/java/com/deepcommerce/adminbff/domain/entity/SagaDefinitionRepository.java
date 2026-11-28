package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SagaDefinitionRepository extends JpaRepository<SagaDefinition, Long> {
    Optional<SagaDefinition> findBySagaType(String sagaType);
    List<SagaDefinition> findByActiveTrue();
    boolean existsBySagaType(String sagaType);
}
