package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.config.Referential;
import com.deepcommerce.adminbff.domain.config.ReferentialRepository;
import com.deepcommerce.adminbff.domain.job.ImportExportJob;
import com.deepcommerce.adminbff.domain.job.ImportExportJobRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class ImportExportController {

    private final MessageSource messageSource;
    private final ImportExportJobRepository jobRepository;
    private final ReferentialRepository referentialRepository;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/import-export-jobs")
    public Result<PageResult<JobResp>> listJobs(
            @RequestParam(required = false) String jobType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<ImportExportJob> list = (jobType != null && !jobType.isEmpty())
                ? jobRepository.findByJobTypeOrderByCreatedAtDesc(jobType)
                : jobRepository.findTop50ByOrderByCreatedAtDesc();
        List<JobResp> dtos = list.stream().map(this::toResp).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<JobResp> data = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(data, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/import-jobs")
    public Result<JobResp> createImportJob(@RequestBody JobReq req) {
        ImportExportJob job = new ImportExportJob();
        job.setJobType("IMPORT");
        job.setEntityType(req.entityType());
        job.setName(req.name());
        job.setStatus("PENDING");
        job.setCreatedBy(UserContext.get().getUserId());
        ImportExportJob saved = jobRepository.save(job);
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/import-jobs/{id}/upload")
    public Result<JobResp> uploadImportFile(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        ImportExportJob job = jobRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.job.notFound")));

        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.file.empty"));
        }

        String entityType = job.getEntityType();
        if (!"REFERENTIAL".equalsIgnoreCase(entityType)) {
            job.setStatus("FAILED");
            job.setErrorLog("Import for entity type " + entityType + " is not yet implemented.");
            job.setCompletedAt(LocalDateTime.now());
            return Result.ok(toResp(jobRepository.save(job)), TraceContext.getOrCreate());
        }

        job.setStatus("RUNNING");
        jobRepository.save(job);

        int total = 0, success = 0, fail = 0;
        StringBuilder errors = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) {
                errors.append("Empty CSV file\n");
            } else {
                String line;
                int lineNum = 1;
                while ((line = reader.readLine()) != null) {
                    lineNum++;
                    if (line.trim().isEmpty()) continue;
                    total++;
                    String[] cols = line.split(",", -1);
                    if (cols.length < 5) {
                        fail++;
                        errors.append("Line ").append(lineNum).append(": insufficient columns\n");
                        continue;
                    }
                    try {
                        Referential ref = new Referential();
                        ref.setCategory(cols[0].trim());
                        ref.setCode(cols[1].trim());
                        ref.setValue(cols[2].trim());
                        ref.setLocale(cols[3].trim().isEmpty() ? "en" : cols[3].trim());
                        ref.setSortOrder(Integer.parseInt(cols[4].trim()));
                        ref.setActive(cols.length < 6 || !"false".equalsIgnoreCase(cols[5].trim()));
                        referentialRepository.save(ref);
                        success++;
                    } catch (Exception e) {
                        fail++;
                        errors.append("Line ").append(lineNum).append(": ").append(e.getMessage()).append("\n");
                    }
                }
            }
        } catch (Exception e) {
            log.error("Import processing failed", e);
            errors.append("Processing error: ").append(e.getMessage()).append("\n");
        }

        job.setStatus(fail > 0 && success == 0 ? "FAILED" : "COMPLETED");
        job.setTotalRecords(total);
        job.setSuccessRecords(success);
        job.setFailRecords(fail);
        job.setErrorLog(errors.length() > 0 ? errors.toString() : null);
        job.setCompletedAt(LocalDateTime.now());
        ImportExportJob saved = jobRepository.save(job);
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/export-jobs")
    public Result<JobResp> createExportJob(@RequestBody JobReq req) {
        if (!"REFERENTIAL".equalsIgnoreCase(req.entityType())) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                    "Export for entity type " + req.entityType() + " is not yet implemented.");
        }

        ImportExportJob job = new ImportExportJob();
        job.setJobType("EXPORT");
        job.setEntityType(req.entityType());
        job.setName(req.name());
        job.setStatus("RUNNING");
        job.setCreatedBy(UserContext.get().getUserId());
        job = jobRepository.save(job);

        List<Referential> refs = referentialRepository.findAll();
        job.setStatus("COMPLETED");
        job.setTotalRecords(refs.size());
        job.setSuccessRecords(refs.size());
        job.setFileUrl("/admin/api/v1/exports/" + job.getId() + "/download");
        job.setCompletedAt(LocalDateTime.now());
        job = jobRepository.save(job);
        return Result.ok(toResp(job), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/import-export-jobs/{id}")
    public Result<Void> deleteJob(@PathVariable Long id) {
        jobRepository.deleteById(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/import-templates/{entityType}")
    public Result<String> getImportTemplate(@PathVariable String entityType) {
        if (!"REFERENTIAL".equalsIgnoreCase(entityType)) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                    "Template for entity type " + entityType + " is not yet implemented.");
        }
        List<Referential> refs = referentialRepository.findAll();
        List<Referential> sample = refs.stream().limit(3).toList();
        StringBuilder csv = new StringBuilder();
        csv.append("category,code,value,locale,sortOrder,active\n");
        if (sample.isEmpty()) {
            csv.append("COUNTRY,CN,China,en,1,true\n");
        } else {
            for (Referential r : sample) {
                csv.append(r.getCategory()).append(",")
                   .append(r.getCode()).append(",")
                   .append(r.getValue()).append(",")
                   .append(r.getLocale()).append(",")
                   .append(r.getSortOrder()).append(",")
                   .append(r.isActive()).append("\n");
            }
        }
        return Result.ok(csv.toString(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/exports/{id}/download")
    public Result<String> downloadExport(@PathVariable Long id) {
        ImportExportJob job = jobRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.job.notFound")));
        if (!"EXPORT".equals(job.getJobType()) || !"COMPLETED".equals(job.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Export job not completed");
        }
        if (!"REFERENTIAL".equalsIgnoreCase(job.getEntityType())) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "Download not implemented for this entity type");
        }
        List<Referential> refs = referentialRepository.findAll();
        StringBuilder csv = new StringBuilder();
        csv.append("category,code,value,locale,sortOrder,active\n");
        for (Referential r : refs) {
            csv.append(r.getCategory()).append(",")
               .append(r.getCode()).append(",")
               .append(r.getValue()).append(",")
               .append(r.getLocale()).append(",")
               .append(r.getSortOrder()).append(",")
               .append(r.isActive()).append("\n");
        }
        return Result.ok(csv.toString(), TraceContext.getOrCreate());
    }

    private JobResp toResp(ImportExportJob e) {
        return new JobResp(e.getId(), e.getJobType(), e.getEntityType(), e.getName(), e.getStatus(),
                e.getTotalRecords() != null ? e.getTotalRecords() : 0,
                e.getSuccessRecords() != null ? e.getSuccessRecords() : 0,
                e.getFailRecords() != null ? e.getFailRecords() : 0,
                e.getErrorLog(), e.getFileUrl(), e.getCreatedBy(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getCompletedAt() != null ? e.getCompletedAt().toString() : null);
    }

    public record JobReq(String entityType, String name, Integer recordCount) {}
    public record JobResp(Long id, String jobType, String entityType, String name, String status,
                          int totalRecords, int successRecords, int failRecords,
                          String errorLog, String fileUrl, String createdBy,
                          String createdAt, String completedAt) {}
}
