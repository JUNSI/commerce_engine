package com.deepcommerce.adapterframework.reconciliation.domain.repository;

import com.deepcommerce.adapterframework.reconciliation.domain.entity.ReconciliationTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReconciliationTaskRepository extends JpaRepository<ReconciliationTask, Long> {
    List<ReconciliationTask> findByVendorAndStatus(String vendor, String status);
}
