package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.ownership.CommerceCheckoutOrderReads;
import com.deepcommerce.order.infrastructure.checkout.CheckoutOrderReference;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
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

@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.checkout", name = {"http.enabled", "delegation.enabled"}, havingValue = "true")
class LegacyCheckoutOrderReadEndpoint {
    private final CommerceIdentityVerifier identities;
    private final ConfiguredCheckoutAdmissionAuthority authority;
    private final CommerceCheckoutOrderReads reads;

    LegacyCheckoutOrderReadEndpoint(CommerceIdentityVerifier identities, ConfiguredCheckoutAdmissionAuthority authority,
            CommerceCheckoutOrderReads reads) {
        this.identities = identities;
        this.authority = authority;
        this.reads = reads;
    }

    record DetailEnvelope(CommerceCheckoutOrderReads.OrderDetail data) {}

    @GetMapping(path = "/internal/commerce/checkout/orders/{kind}/{reference}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DetailEnvelope> read(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String kind, @PathVariable String reference) {
        var caller = identities.authenticateService(authorization);
        authority.authorizeDelegation(caller);
        final CheckoutOrderReference lookup;
        try {
            lookup = new CheckoutOrderReference(CheckoutOrderReference.Kind.valueOf(kind), reference);
        } catch (IllegalArgumentException invalid) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DetailEnvelope(reads.find(caller, lookup)));
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<CheckoutOrderEndpoint.ErrorEnvelope> requestFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new CheckoutOrderEndpoint.ErrorEnvelope(failure.getErrorCode().getCode(),
                        failure.getErrorCode().getMessage(), System.currentTimeMillis()));
    }
}
