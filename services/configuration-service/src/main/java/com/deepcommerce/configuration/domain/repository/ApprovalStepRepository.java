package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ApprovalStepRepository extends JpaRepository<ApprovalStep, Long> {
    List<ApprovalStep> findByInstanceIdOrderByStepOrderAsc(Long instanceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ApprovalStep s where s.instanceId = :id order by s.stepOrder")
    List<ApprovalStep> lockSteps(@Param("id") Long instanceId);
}
