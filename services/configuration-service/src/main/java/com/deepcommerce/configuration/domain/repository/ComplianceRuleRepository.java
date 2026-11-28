package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ComplianceRuleRepository extends JpaRepository<ComplianceRule, Long> {
}
