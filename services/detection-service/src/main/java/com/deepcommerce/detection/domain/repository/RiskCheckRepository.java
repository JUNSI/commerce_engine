package com.deepcommerce.detection.domain.repository;

import com.deepcommerce.detection.domain.entity.RiskCheck;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RiskCheckRepository extends JpaRepository<RiskCheck, Long> {
    Optional<RiskCheck> findByCheckNo(String checkNo);
}
