package com.deepcommerce.compliance.domain.repository;

import com.deepcommerce.compliance.domain.entity.ComplianceCheck;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ComplianceCheckRepository extends JpaRepository<ComplianceCheck, Long> {
    Optional<ComplianceCheck> findByCheckNo(String checkNo);
}
