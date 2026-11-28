package com.deepcommerce.importexport.domain.repository;

import com.deepcommerce.importexport.domain.entity.ImportJob;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ImportJobRepository extends JpaRepository<ImportJob, Long> {
    Optional<ImportJob> findByJobNo(String jobNo);

    Page<ImportJob> findByJobTypeAndEntityType(String jobType, String entityType, Pageable pageable);

    List<ImportJob> findByStatusAndTenantId(String status, String tenantId);

    Page<ImportJob> findByTenantId(String tenantId, Pageable pageable);
}
