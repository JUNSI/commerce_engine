package com.deepcommerce.importexport.application.service;

import com.deepcommerce.importexport.domain.entity.ImportJob;
import com.deepcommerce.importexport.domain.repository.ImportJobRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ImportJobService {
    private final ImportJobRepository repository;

    public ImportJob findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Job not found: " + id));
    }

    public ImportJob findByJobNo(String jobNo) {
        return repository.findByJobNo(jobNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Job not found: " + jobNo));
    }

    public Page<ImportJob> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public Page<ImportJob> listByTypeAndEntity(String jobType, String entityType, Pageable pageable) {
        return repository.findByJobTypeAndEntityType(jobType, entityType, pageable);
    }

    @Transactional
    public ImportJob create(ImportJob job) {
        job.setJobNo("JOB" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        job.setStatus("PENDING");
        job.setSuccessRecords(0);
        job.setFailedRecords(0);
        return repository.save(job);
    }

    @Transactional
    public ImportJob start(Long id) {
        ImportJob job = findById(id);
        job.setStatus("RUNNING");
        job.setStartedAt(LocalDateTime.now());
        return repository.save(job);
    }

    @Transactional
    public ImportJob complete(Long id, int successRecords, int failedRecords, String errorLog) {
        ImportJob job = findById(id);
        job.setStatus("COMPLETED");
        job.setCompletedAt(LocalDateTime.now());
        job.setSuccessRecords(successRecords);
        job.setFailedRecords(failedRecords);
        job.setErrorLog(errorLog);
        return repository.save(job);
    }

    @Transactional
    public ImportJob fail(Long id, String errorLog) {
        ImportJob job = findById(id);
        job.setStatus("FAILED");
        job.setCompletedAt(LocalDateTime.now());
        job.setErrorLog(errorLog);
        return repository.save(job);
    }

    @Transactional
    public void delete(Long id) {
        repository.deleteById(id);
    }
}
