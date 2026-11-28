package com.deepcommerce.compliance.domain.repository;

import com.deepcommerce.compliance.domain.entity.ComplianceRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ComplianceRuleRepository extends JpaRepository<ComplianceRule, Long> {
    List<ComplianceRule> findByRuleTypeAndActive(String ruleType, Boolean active);
    List<ComplianceRule> findByActive(Boolean active);
}
