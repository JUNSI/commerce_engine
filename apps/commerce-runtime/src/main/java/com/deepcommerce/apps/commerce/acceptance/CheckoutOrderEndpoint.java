package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.checkout.http", name = "enabled", havingValue = "true")
class CheckoutOrderEndpoint {
    private final CommerceIdentityVerifier identities;
    private final ObjectProvider<CheckoutAdmissionAuthority> authorities;
    private final OrderAcceptanceCommand acceptance;
    private final CheckoutOrderInputBinding inputs;

    CheckoutOrderEndpoint(CommerceIdentityVerifier identities, ObjectProvider<CheckoutAdmissionAuthority> authorities,
            OrderAcceptanceCommand acceptance, ObjectMapper mapper) {
        this.identities = identities;
        this.authorities = authorities;
        this.acceptance = acceptance;
        this.inputs = new CheckoutOrderInputBinding(mapper);
    }

    record OrderEnvelope(OrderData data) {}
    record OrderData(String orderId, long version) {}
    record ErrorEnvelope(String code, String message, long timestamp) {}

    @PostMapping(path = "/api/v1/orders", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<OrderEnvelope> create(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            HttpServletRequest request) throws IOException {
        var caller = identities.authenticateService(authorization);
        var authority = authorities.getIfUnique();
        if (authority == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var input = inputs.bind(channel, request.getInputStream());
        var scope = authority.authorize(caller, input);
        var result = acceptance.acceptCheckout(caller, scope, key, input, authority);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new OrderEnvelope(new OrderData(Long.toString(result.orderId()), result.version())));
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<ErrorEnvelope> requestFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT, CHECKOUT_REQUOTE_REQUIRED -> HttpStatus.CONFLICT;
            case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ErrorEnvelope(failure.getErrorCode().getCode(), failure.getErrorCode().getMessage(),
                        System.currentTimeMillis()));
    }
}
