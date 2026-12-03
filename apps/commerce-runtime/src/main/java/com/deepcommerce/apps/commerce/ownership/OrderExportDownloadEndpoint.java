package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/** Streams only a completed artifact to a separately authorized download service. */
@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = OrderExportDownloadEndpoint.SETTINGS, name = "enabled", havingValue = "true")
class OrderExportDownloadEndpoint {
    static final String SETTINGS = "ce.order-export.download";
    private static final String CONTRACT = "X-CE-Order-Export-Download";

    private final CommerceIdentityVerifier identities;
    private final CommerceOrderExportJobs jobs;
    private final ServiceScopeGrants grants;

    OrderExportDownloadEndpoint(CommerceIdentityVerifier identities, CommerceOrderExportJobs jobs, Environment environment) {
        this.identities = identities;
        this.jobs = jobs;
        this.grants = ServiceScopeGrants.load(environment, SETTINGS);
    }

    @GetMapping({"/internal/commerce/order-export-jobs/{id}/download",
            "/internal/commerce/order-export-jobs/by-job-number/{jobNumber:[0-9a-f]{32}}/download"})
    void download(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("tenant") String tenant, @RequestParam("maison") String maison,
            @RequestParam("market") String market, @RequestParam("seller") String seller,
            @PathVariable(name = "id", required = false) Long id,
            @PathVariable(name = "jobNumber", required = false) String jobNumber,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        TransactionScope scope;
        try {
            scope = new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                    new SellingLegalEntityId(seller));
        } catch (IllegalArgumentException invalid) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        var caller = identities.authenticate(authorization, scope.tenantId(), Kind.SERVICE);
        if (!grants.allows(caller, scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (id != null && id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        try (var artifact = jobNumber == null ? jobs.openDownload(caller, scope, id)
                : jobs.openDownloadByNumber(caller, scope, jobNumber)) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"orders.csv\"");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader(CONTRACT, "v1");
            response.setContentType("text/csv;charset=UTF-8");
            response.setContentLengthLong(artifact.bytes());
            if (!"HEAD".equals(request.getMethod())) {
                copy(artifact, response);
            }
        } catch (IOException failure) {
            if (response.isCommitted()) {
                throw failure;
            }
            response.reset();
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
    }

    private static void copy(OrderExportArtifacts.Download artifact, HttpServletResponse response) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long remaining = artifact.bytes();
        var source = artifact.contents();
        var output = response.getOutputStream();
        if (remaining == 0 && source.read() != -1) {
            throw new IOException("Sealed export differs from its recorded size");
        }
        while (remaining > 0) {
            int count = source.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count <= 0 || (count == remaining && source.read() != -1)) {
                throw new IOException("Sealed export differs from its recorded size");
            }
            output.write(buffer, 0, count);
            remaining -= count;
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> requestFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).header(CONTRACT, "v1").build();
    }
}
