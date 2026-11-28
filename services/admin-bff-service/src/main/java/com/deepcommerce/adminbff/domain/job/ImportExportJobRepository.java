package com.deepcommerce.adminbff.domain.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ImportExportJobRepository extends JpaRepository<ImportExportJob, Long> {
    List<ImportExportJob> findByJobTypeOrderByCreatedAtDesc(String jobType);
    List<ImportExportJob> findTop50ByOrderByCreatedAtDesc();
}
