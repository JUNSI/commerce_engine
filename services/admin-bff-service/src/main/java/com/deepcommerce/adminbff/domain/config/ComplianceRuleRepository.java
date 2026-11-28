package com.deepcommerce.adminbff.domain.config;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ComplianceRuleRepository extends JpaRepository<ComplianceRule, Long> {
}
