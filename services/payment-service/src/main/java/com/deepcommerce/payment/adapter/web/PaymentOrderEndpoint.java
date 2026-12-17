package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.payment.application.service.PaymentOrderAccess.Action;
import com.deepcommerce.payment.application.service.PaymentOrderCommands;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Caller;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Failure;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Intent;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Receipt;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.Rejection;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;

/** Compatibility only. No public route or mesh grant is enabled by default. */
@RestController
@RequestMapping("/api/v1/payments")
@ConditionalOnProperty(name = "ce.payment.legacy-http.enabled", havingValue = "true")
public class PaymentOrderEndpoint {
    private static final Set<String> FIELDS = Set.of("orderNo", "method", "paymentMethod", "amount", "currency");
    private final PaymentOrderCommands commands;
    private final ObjectMapper mapper;

    public PaymentOrderEndpoint(PaymentOrderCommands commands, ObjectMapper mapper) {
        this.commands = commands;
        this.mapper = mapper.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<?> create(HttpServletRequest request) {
        return submit(request, Action.CREATE);
    }

    @PostMapping(path = "/preauthorize", consumes = "application/json")
    public ResponseEntity<?> preauthorize(HttpServletRequest request) {
        return submit(request, Action.PREAUTHORIZE);
    }

    @GetMapping("/by-payment-no/{number}")
    public ResponseEntity<?> read(@PathVariable("number") String number, HttpServletRequest request) {
        return ok(commands.read(caller(request), number));
    }

    @PostMapping("/by-payment-no/{number}/cancel-preauth")
    public ResponseEntity<?> cancel(@PathVariable("number") String number, HttpServletRequest request) {
        return ok(commands.cancel(caller(request), number, header(request, "Idempotency-Key"),
                TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> submit(HttpServletRequest request, Action action) {
        Caller caller = caller(request);
        String key = header(request, "Idempotency-Key");
        try {
            var body = mapper.readTree(request.getInputStream());
            if (body == null || !body.isObject() || body.size() != 4
                    || body.has("method") == body.has("paymentMethod")
                    || !body.path("amount").isNumber()) throw new Rejection(Failure.BAD_REQUEST);
            body.fieldNames().forEachRemaining(name -> {
                if (!FIELDS.contains(name)) throw new Rejection(Failure.BAD_REQUEST);
            });
            Intent intent = new Intent(body.path("orderNo").textValue(),
                    body.path(body.has("method") ? "method" : "paymentMethod").textValue(),
                    body.path("amount").decimalValue(), body.path("currency").textValue());
            return ok(commands.create(caller, key, action, intent, TraceContext.getOrCreate()));
        } catch (IOException ex) {
            throw new Rejection(Failure.BAD_REQUEST);
        }
    }

    private static Caller caller(HttpServletRequest request) {
        String credential = header(request, "Authorization");
        if (credential == null || credential.isBlank()) throw new Rejection(Failure.UNAUTHENTICATED);
        return new Caller(credential, header(request, "X-CE-Tenant-Id"), header(request, "X-Channel"));
    }

    private static String header(HttpServletRequest request, String name) {
        var values = Collections.list(request.getHeaders(name));
        if (values.size() > 1 || (!values.isEmpty() && values.get(0).contains(","))) {
            throw new Rejection(Failure.BAD_REQUEST);
        }
        return values.isEmpty() ? null : values.get(0);
    }

    private static ResponseEntity<Result<Receipt>> ok(Receipt receipt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(receipt, TraceContext.getOrCreate()));
    }

    @ExceptionHandler({Rejection.class, DataIntegrityViolationException.class})
    ResponseEntity<?> rejection(RuntimeException ex) {
        Failure failure = ex instanceof Rejection rejected ? rejected.failure() : Failure.CONFLICT;
        int status = switch (failure) {
            case BAD_REQUEST -> 400;
            case UNAUTHENTICATED -> 401;
            case DENIED -> 403;
            case NOT_FOUND -> 404;
            case CONFLICT -> 409;
            case UNAVAILABLE -> 503;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new Error(failure.name(), TraceContext.getOrCreate()));
    }

    record Error(String code, String traceId) {}
}
