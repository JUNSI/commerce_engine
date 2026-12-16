package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Collections;
import java.util.UUID;

/** The configured authority supplies the checkout selection. No identity, prices or quote ID from JSON. */
@RestController
@Profile("commerce-api")
@ConditionalOnProperty(name = "ce.commerce.checkout.enabled", havingValue = "true")
class CheckoutOrderEndpoint {
    private final CommerceIdentityVerifier identities;
    private final CheckoutAdmissionAuthority authority;
    private final CheckoutOrderInputBinding binding;
    private final QuotedOrderWrites drafts;

    CheckoutOrderEndpoint(CommerceIdentityVerifier identities, CheckoutAdmissionAuthority authority,
                          CheckoutOrderInputBinding binding, QuotedOrderWrites drafts) {
        this.identities = identities;
        this.authority = authority;
        this.binding = binding;
        this.drafts = drafts;
    }

    @PostMapping(value = "/api/v1/orders", consumes = "application/json")
    ResponseEntity<?> create(HttpServletRequest request) {
        var trace = UUID.randomUUID().toString().replace("-", "");
        try {
            var token = header(request, HttpHeaders.AUTHORIZATION, DcErrorCode.UNAUTHORIZED);
            TenantId tenant;
            try {
                tenant = new TenantId(header(request, OwnershipEnforcementFilter.HEADER_TENANT_ID, DcErrorCode.FORBIDDEN));
            } catch (IllegalArgumentException invalid) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
            var caller = identities.authenticate(token, tenant, Kind.CUSTOMER);
            var key = header(request, "Idempotency-Key", DcErrorCode.INVALID_REQUEST);
            var channel = header(request, "X-Channel", DcErrorCode.INVALID_REQUEST);
            var input = binding.bind(channel, request.getInputStream());
            var selected = authority.authorize(caller, input);
            if (selected == null || !tenant.value().equals(selected.scope().getTenantId())) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
            var access = identities.authorizeWrite(token, tenant, Kind.CUSTOMER, WriteOperation.ORDER_WRITE, selected.scope());
            if (!access.caller().issuer().equals(caller.issuer()) || !access.caller().subject().equals(caller.subject())) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
            var accepted = drafts.accept(access, selected.cartId(), selected.quoteId(), key, input);
            return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                    .body(new Envelope(new Detail(accepted.orderId(), accepted.reference(), accepted.status()), trace));
        } catch (DcException failure) {
            int status = switch (failure.getErrorCode()) {
                case UNAUTHORIZED -> 401;
                case FORBIDDEN, NOT_FOUND -> 403;
                case INVALID_REQUEST -> 400;
                case CONFLICT, CHECKOUT_REQUOTE_REQUIRED -> 409;
                default -> failure.isRetryable() ? 503 : 500;
            };
            return error(status, failure.getErrorCode(), trace);
        } catch (IOException malformed) {
            return error(400, DcErrorCode.INVALID_REQUEST, trace);
        } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException failure) {
            return error(503, DcErrorCode.INTERNAL_ERROR, trace);
        }
    }

    private static String header(HttpServletRequest request, String name, DcErrorCode code) {
        var values = Collections.list(request.getHeaders(name));
        if (values.size() != 1 || values.get(0).isBlank() || values.get(0).contains(",")) throw new DcException(code);
        return values.get(0);
    }

    private static ResponseEntity<?> error(int status, DcErrorCode code, String trace) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new Failure(code.getCode(), code.getMessage(), trace));
    }

    record Detail(String orderId, String orderNumber, String status) {}
    record Envelope(Detail data, String traceId) {}
    record Failure(String code, String message, String traceId) {}
}
