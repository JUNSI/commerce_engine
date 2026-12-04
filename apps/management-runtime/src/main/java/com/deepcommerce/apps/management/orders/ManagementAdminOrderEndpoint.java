package com.deepcommerce.apps.management.orders;

import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.common.web.dto.OrderReadViews.Filter;
import com.deepcommerce.common.web.dto.OrderReadViews.Summary;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

@RestController
@ConditionalOnProperty(prefix = "ce.admin-order-read", name = "enabled", havingValue = "true")
class ManagementAdminOrderEndpoint {
    private final ManagementAdminOrders orders;

    ManagementAdminOrderEndpoint(ManagementAdminOrders orders) {
        this.orders = orders;
    }

    record Query(String status, String search, String orderNumber, Long customerId,
                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate, Integer page, Integer size, String sort) {
        Filter filter(int defaultSize) {
            return new Filter(status, search, orderNumber, customerId, startDate, endDate,
                    page == null ? 0 : page, size == null ? defaultSize : size, sort);
        }
    }

    record OrderPage(List<Summary> data, int page, int size, long totalElements, long totalPages) {}

    @GetMapping("/api/v1/admin/orders")
    ResponseEntity<OrderPage> list(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @ModelAttribute Query query) {
        requireAdminChannel(channel);
        var result = orders.list(authorization, query.filter(20));
        long total = result.getTotal();
        long pages = total / result.getSize() + (total % result.getSize() == 0 ? 0 : 1);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new OrderPage(
                result.getData(), result.getPage(), result.getSize(), total, pages));
    }

    @GetMapping("/admin/api/v1/orders")
    ResponseEntity<Result<PageResult<Summary>>> listForConsole(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @ModelAttribute Query query) {
        requireAdminChannel(channel);
        return ok(orders.list(authorization, query.filter(10)));
    }

    @GetMapping({"/api/v1/admin/orders/{id}", "/admin/api/v1/orders/{id}"})
    ResponseEntity<Result<Detail>> detail(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @PathVariable("id") long id) {
        requireAdminChannel(channel);
        if (id <= 0) {
            throw new IllegalArgumentException("An order ID must be positive");
        }
        return ok(orders.detail(authorization, id));
    }

    private static void requireAdminChannel(String channel) {
        if (!"ADMIN".equals(channel)) {
            throw new IllegalArgumentException("An admin request must identify its channel");
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Result<Void>> denied(DcException failure) {
        return error(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> identityFailure(ResponseStatusException failure) {
        return error(failure.getStatusCode());
    }

    @ExceptionHandler({IllegalArgumentException.class, BindException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Result<Void>> invalid() {
        return error(HttpStatus.BAD_REQUEST);
    }

    private static <T> ResponseEntity<Result<T>> ok(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(value, TraceContext.getOrCreate()));
    }

    private static ResponseEntity<Result<Void>> error(HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(
                Result.error(Integer.toString(status.value()), HttpStatus.valueOf(status.value()).getReasonPhrase()));
    }
}
