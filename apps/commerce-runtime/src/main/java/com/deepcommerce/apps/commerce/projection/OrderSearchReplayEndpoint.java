package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.platform.error.DcException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


/** POST accepts only the target tuple and original event ID. No payload or destination is caller-controlled. */
@RestController
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.replay.enabled", havingValue = "true")
class OrderSearchReplayEndpoint {
    record Receipt(String eventId) {}

    private final OrderSearchReplayCommand command;

    OrderSearchReplayEndpoint(OrderSearchReplayCommand command) {
        this.command = command;
    }

    @PostMapping(consumes = "application/json", value = "/internal/v1/order-search/events/{eventId}/replay")
    ResponseEntity<Receipt> replay(@PathVariable("eventId") String eventId, @RequestBody byte[] body,
                                   HttpServletRequest request) {
        var bearer = OrderSearchRequest.bearer(request);
        if (bearer == null) return error(401);
        OrderSearchRequest target;
        try {
            target = OrderSearchRequest.parse(body, false);
        } catch (java.io.IOException | IllegalArgumentException invalid) {
            return error(400);
        }
        try {
            return ResponseEntity.accepted().cacheControl(org.springframework.http.CacheControl.noStore())
                    .body(new Receipt(command.replay(bearer, target.scope(), eventId)));
        } catch (DcException failure) {
            return error(switch (failure.getErrorCode()) {
                case UNAUTHORIZED -> 401;
                case FORBIDDEN -> 403;
                case NOT_FOUND -> 404;
                case CONFLICT -> 409;
                case INVALID_REQUEST -> 400;
                default -> 503;
            });
        } catch (RuntimeException unavailable) {
            return error(503);
        }
    }

    private static ResponseEntity<Receipt> error(int status) {
        return ResponseEntity.status(status).cacheControl(org.springframework.http.CacheControl.noStore()).build();
    }
}
