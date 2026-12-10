package com.deepcommerce.admindomain.domain.approval;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ApprovalRepository extends JpaRepository<Approval, Long> {
    Optional<Approval> findByApprovalNo(String approvalNo);
    Page<Approval> findByStatus(String status, Pageable pageable);
}
