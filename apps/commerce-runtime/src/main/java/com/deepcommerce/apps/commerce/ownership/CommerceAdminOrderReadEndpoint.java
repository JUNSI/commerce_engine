package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.common.web.dto.OrderReadViews;
import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.common.web.dto.OrderReadViews.Filter;
import com.deepcommerce.common.web.dto.OrderReadViews.Owned;
import com.deepcommerce.common.web.dto.OrderReadViews.Summary;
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
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDate;
import java.util.Set;

/** Delegation endpoint for Management's explicitly scoped order reads. */
@RestController
@Profile("commerce-api")
@RequestMapping(OrderReadViews.INTERNAL_PATH)
@ConditionalOnProperty(prefix = CommerceAdminOrderReadEndpoint.SETTINGS, name = "enabled", havingValue = "true")
class CommerceAdminOrderReadEndpoint {
    static final String SETTINGS = "ce.admin-order-read";
    private final CommerceIdentityVerifier identities;
    private final CommerceAdminOrderReads reads;
    private final ServiceScopeGrants grants;

    CommerceAdminOrderReadEndpoint(CommerceIdentityVerifier identities, CommerceAdminOrderReads reads,
            Environment environment) {
        this.identities = identities;
        this.reads = reads;
        this.grants = ServiceScopeGrants.load(environment, SETTINGS);
    }

    record Access(String tenant, String maison, String market, String seller, Set<String> channels, Set<String> stores) {
        Access {
            if (stores == null) {
                stores = Set.of();
            }
        }

        TransactionScope scope() {
            if (tenant == null || maison == null || market == null || seller == null) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
            return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                    new SellingLegalEntityId(seller));
        }
    }

    @GetMapping
    ResponseEntity<Owned<PageResult<Summary>>> list(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @ModelAttribute Access access,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "orderNumber", required = false) String orderNumber,
            @RequestParam(name = "customerId", required = false) Long customerId,
            @RequestParam(name = "startDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(name = "endDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", required = false) String sort) {
        var scope = authorize(authorization, access);
        return response(HttpStatus.OK).body(new Owned<>(scope, reads.list(scope, access.channels(), access.stores(),
                new Filter(status, search, orderNumber, customerId, startDate, endDate, page, size, sort))));
    }

    @GetMapping("/{id}")
    ResponseEntity<Owned<Detail>> detail(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @ModelAttribute Access access, @PathVariable("id") long id) {
        var scope = authorize(authorization, access);
        if (id <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return response(HttpStatus.OK).body(new Owned<>(scope, reads.detail(scope, access.channels(), access.stores(), id)));
    }

    private TransactionScope authorize(String authorization, Access access) {
        var scope = access.scope();
        var caller = identities.authenticate(authorization, scope.tenantId(), Kind.SERVICE);
        if (!grants.allows(caller, scope) || !OrderReadViews.hasBoundedChannels(access.channels())
                || !OrderReadViews.hasBoundedStores(access.stores())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return scope;
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> denied(DcException failure) {
        return response(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        }).build();
    }

    @ExceptionHandler({IllegalArgumentException.class, BindException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Void> invalid() {
        return response(HttpStatus.BAD_REQUEST).build();
    }

    private static ResponseEntity.BodyBuilder response(HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header(OrderReadViews.CONTRACT_HEADER, OrderReadViews.CONTRACT_VERSION);
    }
}
