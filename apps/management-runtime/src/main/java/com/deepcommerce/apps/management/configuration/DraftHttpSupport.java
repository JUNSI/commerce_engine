package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.regex.Pattern;

abstract class DraftHttpSupport {
    // Hibernate can report a schema-qualified constraint or H2's generated index name.
    private static final Pattern DRAFT_KEY = Pattern.compile(
            "(?i)^\"?(?:[a-z0-9_$]+\\.)?uk_config_draft_scope_key(?:_index_[a-z0-9]+(?= ON |$))?(?: ON |$)");
    private static final int MAX_DRAFT_BYTES = 8192;
    private final ObjectMapper mapper;

    DraftHttpSupport(ObjectMapper mapper) {
        this.mapper = mapper.copy();
        // An actor identifier or configuration string must be supplied as text on the wire.
        this.mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
    }

    final <T> T body(HttpServletRequest request, Class<T> type) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_DRAFT_BYTES + 1);
            if (bytes.length <= MAX_DRAFT_BYTES) {
                T input = mapper.readerFor(type).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .readValue(bytes);
                if (input != null) {
                    return input;
                }
            }
        } catch (IOException malformed) {
            throw invalid();
        }
        throw invalid();
    }

    static void requireAdmin(String channel) {
        if (!"ADMIN".equals(channel)) {
            throw invalid();
        }
    }

    static void requirePositive(long id) {
        if (id <= 0) {
            throw invalid();
        }
    }

    static DcException invalid() {
        return new DcException(DcErrorCode.INVALID_REQUEST);
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Result<Void>> failed(DcException failure) {
        return error(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> identityFailure(ResponseStatusException failure) {
        return error(failure.getStatusCode());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Result<Void>> invalidParameter() {
        return error(HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Result<Void>> constraintFailure(DataIntegrityViolationException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String key = violation.getConstraintName();
                if (key != null && DRAFT_KEY.matcher(key).find()) {
                    return error(HttpStatus.CONFLICT);
                }
            }
        }
        return error(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    static <T> ResponseEntity<Result<T>> result(HttpStatus status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.ok(value, TraceContext.getOrCreate()));
    }

    private static ResponseEntity<Result<Void>> error(HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.error(Integer.toString(status.value()), HttpStatus.valueOf(status.value()).getReasonPhrase()));
    }
}
