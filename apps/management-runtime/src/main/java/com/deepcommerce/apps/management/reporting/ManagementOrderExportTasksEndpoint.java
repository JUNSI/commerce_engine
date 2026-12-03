package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Scoped view of order CSV tasks under the Data Center task contract. */
@RestController
@RequestMapping("/admin/api/v1/imports/exports/tasks")
@ConditionalOnProperty(prefix = "ce.order-export.public-metadata", name = "enabled", havingValue = "true")
class ManagementOrderExportTasksEndpoint {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Task(String jobId, String jobType, String type, String status, Integer totalRecords, String fileUrl) {}
    record TaskPage(List<Task> data, int page, int size, long totalElements, long totalPages) {}

    private final ManagementOrderExportMetadata metadata;
    private final boolean downloadEnabled;

    ManagementOrderExportTasksEndpoint(ManagementOrderExportMetadata metadata,
            @Value("${ce.order-export.public-download.enabled:false}") boolean downloadEnabled) {
        this.metadata = metadata;
        this.downloadEnabled = downloadEnabled;
    }

    @GetMapping
    ResponseEntity<TaskPage> list(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader("X-Channel") String channel, @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "createdAt,desc") String sort) {
        requireAdminChannel(channel);
        var result = metadata.listTasks(authorization, type, page, size, sort);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new TaskPage(
                result.data().stream().map(this::task).toList(), result.page(), result.size(),
                result.totalElements(), result.totalPages()));
    }

    @GetMapping("/" + OrderExportTaskReference.PATH)
    ResponseEntity<Result<Task>> detail(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader("X-Channel") String channel, @PathVariable("jobNumber") String jobNumber) {
        requireAdminChannel(channel);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(task(metadata.detailByNumber(authorization, jobNumber))));
    }

    private Task task(ManagementOrderExportMetadata.Job job) {
        String reference = OrderExportTaskReference.of(job.jobNumber());
        String state = switch (job.state()) {
            case "PENDING" -> "pending";
            case "RUNNING" -> "processing";
            case "COMPLETED" -> "completed";
            case "FAILED" -> "failed";
            default -> throw ManagementOrderExportAccess.unavailable();
        };
        String fileUrl = downloadEnabled && job.downloadable() && "COMPLETED".equals(job.state())
                ? "/api/v1/exports/" + reference + "/download" : null;
        return new Task(reference, "EXPORT", "orders", state, job.rowCount(), fileUrl);
    }

    private static void requireAdminChannel(String channel) {
        if (!"ADMIN".equals(channel)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Result<Void>> requestFailure(DcException failure) {
        return error(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> identityFailure(ResponseStatusException failure) {
        return error(failure.getStatusCode());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Result<Void>> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST);
    }

    private static ResponseEntity<Result<Void>> error(HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.error(Integer.toString(status.value()), HttpStatus.valueOf(status.value()).getReasonPhrase()));
    }
}
