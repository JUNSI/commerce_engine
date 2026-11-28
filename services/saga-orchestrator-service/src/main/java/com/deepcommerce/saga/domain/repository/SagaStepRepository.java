package com.deepcommerce.saga.domain.repository;

import com.deepcommerce.saga.domain.SagaStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SagaStepRepository extends JpaRepository<SagaStep, Long> {
    List<SagaStep> findBySagaInstanceIdOrderByStepOrderAsc(Long sagaInstanceId);
}
