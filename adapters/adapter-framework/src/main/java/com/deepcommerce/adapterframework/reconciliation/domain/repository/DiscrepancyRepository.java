package com.deepcommerce.adapterframework.reconciliation.domain.repository;

import com.deepcommerce.adapterframework.reconciliation.domain.entity.Discrepancy;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DiscrepancyRepository extends JpaRepository<Discrepancy, Long> {
    List<Discrepancy> findByTaskId(Long taskId);
    List<Discrepancy> findByStatus(String status);
}
