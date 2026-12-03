package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Metadata for trusted Management-to-Commerce requests. */
@RestController
@RequestMapping("/internal/commerce/order-export-jobs")
@Profile("commerce-api")
@ConditionalOnProperty(prefix = OrderExportMetadataEndpoint.SETTINGS, name = "enabled", havingValue = "true")
class OrderExportMetadataEndpoint {
    static final String SETTINGS = "ce.order-export.metadata";

    private final CommerceIdentityVerifier identities;
    private final CommerceOrderExportJobs jobs;
    private final ServiceScopeGrants grants;

    OrderExportMetadataEndpoint(CommerceIdentityVerifier identities, CommerceOrderExportJobs jobs, Environment environment) {
        this.identities = identities;
        this.jobs = jobs;
        this.grants = ServiceScopeGrants.load(environment, SETTINGS);
    }

    @GetMapping
    ResponseEntity<PageResult<CommerceOrderExportJobs.Status>> list(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("tenant") String tenant, @RequestParam("maison") String maison,
            @RequestParam("market") String market, @RequestParam("seller") String seller,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", required = false) String sort) {
        var scope = scope(tenant, maison, market, seller);
        var caller = authorize(authorization, scope);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-CE-Order-Export-Metadata", "v1").body(PageResult.of(jobs.list(caller, scope, page, size, sort(sort))));
    }

    @GetMapping("/{id}")
    ResponseEntity<CommerceOrderExportJobs.Status> detail(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("tenant") String tenant, @RequestParam("maison") String maison,
            @RequestParam("market") String market, @RequestParam("seller") String seller,
            @PathVariable("id") long id) {
        var scope = scope(tenant, maison, market, seller);
        var caller = authorize(authorization, scope);
        if (id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return detailResponse(jobs.status(caller, scope, id));
    }

    @GetMapping("/by-job-number/{jobNumber:[0-9a-f]{32}}")
    ResponseEntity<CommerceOrderExportJobs.Status> detailByNumber(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam("tenant") String tenant, @RequestParam("maison") String maison,
            @RequestParam("market") String market, @RequestParam("seller") String seller,
            @PathVariable("jobNumber") String jobNumber) {
        var scope = scope(tenant, maison, market, seller);
        return detailResponse(jobs.statusByNumber(authorize(authorization, scope), scope, jobNumber));
    }

    private static Sort sort(String value) {
        if (value == null) {
            return Sort.unsorted();
        }
        return switch (value) {
            case "createdAt,asc" -> Sort.by(Sort.Direction.ASC, "createdAt");
            case "createdAt,desc" -> Sort.by(Sort.Direction.DESC, "createdAt");
            default -> throw new DcException(DcErrorCode.INVALID_REQUEST);
        };
    }

    private static ResponseEntity<CommerceOrderExportJobs.Status> detailResponse(CommerceOrderExportJobs.Status status) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-CE-Order-Export-Metadata", "v1").body(status);
    }

    private Caller authorize(String authorization, TransactionScope scope) {
        var caller = identities.authenticate(authorization, scope.tenantId(), Kind.SERVICE);
        if (!grants.allows(caller, scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return caller;
    }

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        try {
            return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                    new SellingLegalEntityId(seller));
        } catch (IllegalArgumentException failure) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> requestFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header("X-CE-Order-Export-Metadata", "v1").build();
    }
}
