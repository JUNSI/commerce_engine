package com.deepcommerce.apps.payment.read;

import com.deepcommerce.apps.payment.ownership.PaymentOwnershipOperations;
import com.deepcommerce.common.web.dto.OrderPaymentViews;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static com.deepcommerce.apps.payment.read.PaymentReadAuthorization.identifier;
import static com.deepcommerce.apps.payment.read.PaymentReadAuthorization.Surface.ORDER;
import static com.deepcommerce.apps.payment.read.PaymentReadAuthorization.Surface.STANDALONE;

/** Private projections over the original Payment owner records. */
@RestController
@RequestMapping(OrderPaymentViews.INTERNAL_ROOT)
@ConditionalOnProperty(prefix = PaymentReadAuthorization.PREFIX, name = "enabled", havingValue = "true")
class PaymentReadEndpoint {
    private final PaymentReadAuthorization identities;
    private final PaymentOwnershipOperations payments;
    private final PaymentOrderReads orderPayments;

    PaymentReadEndpoint(PaymentReadAuthorization identities, PaymentOwnershipOperations payments, PaymentOrderReads orderPayments) {
        this.identities = identities;
        this.payments = payments;
        this.orderPayments = orderPayments;
    }

    @GetMapping(OrderPaymentViews.ORDER_PATH + "/{orderId}")
    ResponseEntity<OrderPaymentViews.Snapshot> forOrder(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> parameters, @PathVariable("orderId") long orderId) {
        var scope = authorize(authorization, parameters, ORDER);
        var numbers = parameters.get("orderNumber");
        if (orderId <= 0 || numbers == null || numbers.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var snapshot = orderPayments.read(scope, orderId, number(numbers.get(0)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(OrderPaymentViews.CONTRACT_HEADER, OrderPaymentViews.CONTRACT_VERSION).body(snapshot);
    }

    @GetMapping("/payments")
    ResponseEntity<PageResult<OrderPaymentViews.Payment>> payments(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> parameters, @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        var scope = authorize(authorization, parameters, STANDALONE);
        var result = payments.pagePayments(scope.tenantId(), scope, page(page, size));
        return response(PageResult.of(result.map(PaymentOrderReads::payment)));
    }

    @GetMapping("/payments/by-number")
    ResponseEntity<OrderPaymentViews.Payment> payment(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> parameters, @RequestParam(name = "number") String number) {
        var scope = authorize(authorization, parameters, STANDALONE);
        return response(PaymentOrderReads.payment(payments.findPaymentByNumber(scope.tenantId(), scope, number(number))));
    }

    @GetMapping("/refunds")
    ResponseEntity<PageResult<OrderPaymentViews.Refund>> refunds(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> parameters, @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        var scope = authorize(authorization, parameters, STANDALONE);
        var result = payments.pageRefunds(scope.tenantId(), scope, page(page, size));
        return response(PageResult.of(result.map(PaymentOrderReads::refund)));
    }

    @GetMapping("/refunds/by-number")
    ResponseEntity<OrderPaymentViews.Refund> refund(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> parameters, @RequestParam(name = "number") String number) {
        var scope = authorize(authorization, parameters, STANDALONE);
        return response(PaymentOrderReads.refund(payments.findRefundByNumber(scope.tenantId(), scope, number(number))));
    }

    private TransactionScope authorize(String authorization, MultiValueMap<String, String> parameters,
                                       PaymentReadAuthorization.Surface surface) {
        TransactionScope scope;
        try {
            scope = new TransactionScope(new TenantId(scopeValue(parameters, "tenant")),
                    new MaisonId(scopeValue(parameters, "maison")), new MarketId(scopeValue(parameters, "market")),
                    new SellingLegalEntityId(scopeValue(parameters, "seller")));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        identities.require(authorization, scope, surface);
        return scope;
    }

    private static String scopeValue(MultiValueMap<String, String> parameters, String field) {
        var values = parameters.get(field);
        return identifier(values != null && values.size() == 1 ? values.get(0) : null);
    }

    private static PageRequest page(int page, int size) {
        if (page < 0 || size < 1 || size > 200 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return PageRequest.of(page, size, Sort.by("id"));
    }

    private static String number(String number) {
        if (number.isBlank() || number.codePointCount(0, number.length()) > 255
                || number.codePoints().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return number;
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> rejected(ResponseStatusException failure) {
        return error(failure.getStatusCode());
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> rejected(DcException failure) {
        if (failure.getErrorCode() == DcErrorCode.PAYMENT_NOT_FOUND || failure.getErrorCode() == DcErrorCode.NOT_FOUND) {
            return error(HttpStatus.NOT_FOUND);
        }
        if (failure.getErrorCode() == DcErrorCode.FORBIDDEN) {
            return error(HttpStatus.FORBIDDEN);
        }
        return error(failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private static ResponseEntity<Void> error(HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }

}
