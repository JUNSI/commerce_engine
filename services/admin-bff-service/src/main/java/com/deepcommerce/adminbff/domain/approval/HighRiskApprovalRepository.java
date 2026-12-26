package com.deepcommerce.adminbff.domain.approval;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HighRiskApprovalRepository extends JpaRepository<HighRiskApproval, Long> {
    Optional<HighRiskApproval> findByRequestNo(String requestNo);

    Optional<HighRiskApproval> findFirstByActionTypeAndTargetTypeAndTargetIdOrderByCreatedAtDesc(
        String actionType, String targetType, String targetId);

    Page<HighRiskApproval> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);

    Page<HighRiskApproval> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
