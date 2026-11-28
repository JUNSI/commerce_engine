package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ApprovalStepRepository extends JpaRepository<ApprovalStep, Long> {
    List<ApprovalStep> findByInstanceIdOrderByStepOrderAsc(Long instanceId);
}
