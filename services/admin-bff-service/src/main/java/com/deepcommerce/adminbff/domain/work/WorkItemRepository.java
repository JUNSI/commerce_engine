package com.deepcommerce.adminbff.domain.work;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface WorkItemRepository extends JpaRepository<WorkItem, Long> {
    Optional<WorkItem> findByWorkId(String workId);

    List<WorkItem> findByStatusInOrderByPriorityAscSlaDeadlineAsc(List<String> statuses);

    List<WorkItem> findByAssigneeAndStatusOrderByPriorityAscSlaDeadlineAsc(String assignee, String status);

    List<WorkItem> findByLockHolderAndLockExpiredAtAfter(String lockHolder, LocalDateTime now);
}
