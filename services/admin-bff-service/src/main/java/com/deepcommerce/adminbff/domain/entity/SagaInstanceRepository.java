package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SagaInstanceRepository extends JpaRepository<SagaInstance, Long> {
    List<SagaInstance> findByOrderNo(String orderNo);
    List<SagaInstance> findByStatusOrderByCreatedAtDesc(String status);
    Optional<SagaInstance> findByOrderNoAndStatusIn(String orderNo, List<String> statuses);
    List<SagaInstance> findTop20ByOrderByCreatedAtDesc();
    long countByStatus(String status);
}
