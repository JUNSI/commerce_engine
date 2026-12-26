package com.deepcommerce.adminbff.domain.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeadLetterOperationRepository extends JpaRepository<DeadLetterOperation, Long> {
    List<DeadLetterOperation> findByEventIdOrderByCreatedAtDescIdDesc(Long eventId);
    List<DeadLetterOperation> findByEventIdInOrderByCreatedAtDescIdDesc(List<Long> eventIds);
}
