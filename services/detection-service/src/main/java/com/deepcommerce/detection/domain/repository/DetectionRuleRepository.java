package com.deepcommerce.detection.domain.repository;

import com.deepcommerce.detection.domain.entity.DetectionRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DetectionRuleRepository extends JpaRepository<DetectionRule, Long> {
    List<DetectionRule> findByActiveOrderByPriorityAsc(Boolean active);
}
