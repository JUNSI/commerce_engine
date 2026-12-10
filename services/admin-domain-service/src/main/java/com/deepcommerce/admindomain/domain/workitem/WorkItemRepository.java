package com.deepcommerce.admindomain.domain.workitem;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WorkItemRepository extends JpaRepository<WorkItem, Long> {
    Optional<WorkItem> findByWorkId(String workId);
    Page<WorkItem> findByStatusIn(List<String> status, Pageable pageable);
}
