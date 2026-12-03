package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.error.DcException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

/** Handles the existing export download contract for Commerce-owned order CSV references. */
@RestController
@ConditionalOnProperty(prefix = "ce.order-export.public-download", name = "enabled", havingValue = "true")
class ManagementOrderExportDownloadEndpoint {
    private final ManagementOrderExportDownload downloads;

    ManagementOrderExportDownloadEndpoint(ManagementOrderExportDownload downloads) {
        this.downloads = downloads;
    }

    @GetMapping("/api/v1/exports/" + OrderExportTaskReference.PATH + "/download")
    void download(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable("jobNumber") String jobNumber, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if ("HEAD".equals(request.getMethod())) {
            headers(response, downloads.sizeByNumber(authorization, jobNumber));
            return;
        }
        try {
            downloads.streamByNumber(authorization, jobNumber, bytes -> {
                headers(response, bytes);
                return response.getOutputStream();
            });
        } catch (IOException failure) {
            if (response.isCommitted()) {
                throw failure;
            }
            response.reset();
            throw ManagementOrderExportAccess.unavailable();
        }
    }

    private static void headers(HttpServletResponse response, long bytes) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"orders.csv\"");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setContentLengthLong(bytes);
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> downloadFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> identityFailure(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore()).build();
    }
}
