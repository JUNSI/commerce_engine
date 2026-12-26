package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ApprovalInstanceRepository extends JpaRepository<ApprovalInstance, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ApprovalInstance> findByInstanceNoAndTargetTypeAndTargetId(String instanceNo, String targetType, String targetId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<ApprovalInstance> findByTargetTypeAndTargetIdAndStatus(String targetType, String targetId, String status);

    Optional<ApprovalInstance> findByInstanceNo(String instanceNo);
    Page<ApprovalInstance> findByInitiator(String initiator, Pageable pageable);
    Page<ApprovalInstance> findByStatus(String status, Pageable pageable);
    List<ApprovalInstance> findByTargetTypeAndTargetId(String targetType, String targetId);
    List<ApprovalInstance> findByStatusAndExpiresAtBefore(String status, java.time.LocalDateTime before);
}
