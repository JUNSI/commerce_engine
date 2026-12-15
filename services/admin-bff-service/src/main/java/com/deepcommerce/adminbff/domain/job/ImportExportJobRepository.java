package com.deepcommerce.adminbff.domain.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ImportExportJobRepository extends JpaRepository<ImportExportJob, Long> {
    List<ImportExportJob> findByCreatedByAndJobTypeOrderByCreatedAtDescIdDesc(String createdBy, String jobType);
    List<ImportExportJob> findByCreatedByOrderByCreatedAtDescIdDesc(String createdBy);
}
