package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PendingEventRepository extends JpaRepository<PendingEvent, Long>, JpaSpecificationExecutor<PendingEvent> {
    List<PendingEvent> findByStatusOrderByCreatedAtAsc(String status);
    List<PendingEvent> findByStatusAndNextRetryAtBefore(String status, LocalDateTime now);
    List<PendingEvent> findByBusinessKey(String businessKey);
    long countByStatus(String status);
}