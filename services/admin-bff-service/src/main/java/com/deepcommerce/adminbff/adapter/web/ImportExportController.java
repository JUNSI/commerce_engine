package com.deepcommerce.adminbff.adapter.web;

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
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class ImportExportController {

    private final MessageSource messageSource;
    private final ImportExportJobRepository jobRepository;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    private String operator() {
        var caller = UserContext.get();
        if (caller == null || caller.getUserId() == null || caller.getUserId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return caller.getUserId();
    }

    private ImportExportJob ownedJob(Long id) {
        String owner = operator();
        return jobRepository.findById(id).filter(job -> owner.equals(job.getCreatedBy()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.job.notFound")));
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/import-export-jobs")
    public Result<PageResult<JobResp>> listJobs(
            @RequestParam(required = false) String jobType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        String owner = operator();
        boolean typed = jobType != null && !jobType.isEmpty();
        var rows = typed ? jobRepository.findByCreatedByAndJobTypeOrderByCreatedAtDescIdDesc(owner, jobType)
                : jobRepository.findByCreatedByOrderByCreatedAtDescIdDesc(owner);
        // Recheck case-sensitive identity before limiting on databases with a folding collation.
        List<JobResp> dtos = rows.stream().filter(job -> owner.equals(job.getCreatedBy()))
                .limit(typed ? Long.MAX_VALUE : 50).map(this::toResp).toList();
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
        job.setCreatedBy(operator());
        ImportExportJob saved = jobRepository.save(job);
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/import-jobs/{id}/upload")
    public Result<JobResp> uploadImportFile(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        ImportExportJob job = ownedJob(id);
        if (!"IMPORT".equals(job.getJobType())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.job.notFound"));
        }

        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.file.empty"));
        }

        job.setStatus("RUNNING");
        jobRepository.save(job);

        // Simulate CSV parsing and counting
        int total = 0, success = 0, fail = 0;
        StringBuilder errors = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine(); // skip header
            if (header == null) {
                errors.append("Empty CSV file\n");
            } else {
                String line;
                int lineNum = 1;
                while ((line = reader.readLine()) != null) {
                    total++;
                    lineNum++;
                    if (line.trim().isEmpty()) continue;
                    // Simple validation: must have at least 2 columns
                    String[] cols = line.split(",", -1);
                    if (cols.length < 2) {
                        fail++;
                        errors.append("Line ").append(lineNum).append(": insufficient columns\n");
                    } else {
                        success++;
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
        // The legacy BFF has no scoped export worker or download endpoint.
        // Never claim the caller's expected count as a completed artifact.
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Export unavailable");
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/import-export-jobs/{id}")
    public Result<Void> deleteJob(@PathVariable Long id) {
        jobRepository.delete(ownedJob(id));
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/import-templates/{entityType}")
    public Result<String> getImportTemplate(@PathVariable String entityType) {
        String csv = switch (entityType.toUpperCase()) {
            case "PRODUCT" -> "sku,name,category,price,status\nSKU001,Product Name,BAG,29999,ACTIVE";
            case "STORE" -> "boutiqueCode,name,country,city,address,leadTime,pickup,bsaod,active\nBJ001,Beijing SKP,CN,Beijing,No.1 SKP Rd,2,true,true,true";
            case "CUSTOMER" -> "customerNo,name,phone,email,tier,status\nCUST001,John Doe,13800000000,john@example.com,STANDARD,ACTIVE";
            case "REFERENTIAL" -> "category,code,value,locale,sortOrder,active\nCOUNTRY,CN,China,en,1,true";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.unknownEntityType", entityType));
        };
        return Result.ok(csv, TraceContext.getOrCreate());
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
