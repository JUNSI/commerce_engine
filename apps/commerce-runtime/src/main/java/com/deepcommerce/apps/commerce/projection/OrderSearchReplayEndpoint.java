package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;

/** POST accepts only the target tuple and original event ID. No payload or destination is caller-controlled. */
@RestController
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.replay.enabled", havingValue = "true")
class OrderSearchReplayEndpoint {
    record Target(String tenant, String maison, String market, String sellingEntity) {}
    record Receipt(String eventId) {}

    private final OrderSearchReplayCommand command;

    OrderSearchReplayEndpoint(OrderSearchReplayCommand command) {
        this.command = command;
    }

    @PostMapping("/internal/v1/order-search/events/{eventId}/replay")
    ResponseEntity<Receipt> replay(@PathVariable("eventId") String eventId, @RequestBody Target target,
                                   HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || headers.get(0).contains(",")) return ResponseEntity.status(401).build();
        TransactionScope scope;
        try {
            scope = TransactionScope.builder().tenantId(target.tenant()).maisonId(target.maison())
                    .marketId(target.market()).sellingEntityId(target.sellingEntity()).build();
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return ResponseEntity.accepted().body(new Receipt(command.replay(headers.get(0), scope, eventId)));
        } catch (DcException failure) {
            return ResponseEntity.status(switch (failure.getErrorCode()) {
                case UNAUTHORIZED -> 401;
                case FORBIDDEN -> 403;
                case NOT_FOUND -> 404;
                case CONFLICT -> 409;
                case INVALID_REQUEST -> 400;
                default -> 503;
            }).build();
        }
    }
}
