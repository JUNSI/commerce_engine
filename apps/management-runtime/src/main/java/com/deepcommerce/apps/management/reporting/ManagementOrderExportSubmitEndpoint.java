package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

@RestController
@ConditionalOnProperty(prefix = "ce.order-export.public-submit", name = "enabled", havingValue = "true")
class ManagementOrderExportSubmitEndpoint {
    private static final int MAX_REQUEST_BYTES = 8192;
    private final ManagementOrderExportAccess access;
    private final CommerceOrderExportClient commerce;
    private final ObjectProvider<CommerceExportSubmitCredentials> credentials;
    private final ObjectReader reader;

    ManagementOrderExportSubmitEndpoint(ManagementOrderExportAccess access, CommerceOrderExportClient commerce,
            ObjectProvider<CommerceExportSubmitCredentials> credentials, ObjectMapper mapper) {
        this.access = access;
        this.commerce = commerce;
        this.credentials = credentials;
        this.reader = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    record Receipt(String jobId, String jobType, String type) {}

    @PostMapping(path = "/admin/api/v1/exports", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Receipt>> submit(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestHeader(name = "X-Channel", required = false) String channel, HttpServletRequest request) {
        var operator = access.requireActiveOperator(authorization, "dc:report:export");
        if (!"ADMIN".equals(channel) || !validKey(key)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        var input = read(request);
        var source = credentials.getIfUnique();
        if (source == null) {
            throw ManagementOrderExportAccess.unavailable();
        }
        String bearer = source.authorization(operator.subject(), operator.scope())
                .orElseThrow(ManagementOrderExportAccess::unavailable);
        String job = commerce.submit(operator.scope(), operator.subject(), bearer, key, input);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(new Receipt(job, "EXPORT", "orders")));
    }

    private JsonNode read(HttpServletRequest request) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length <= MAX_REQUEST_BYTES) {
                JsonNode input = reader.readValue(bytes);
                if (input != null && input.isObject()) {
                    return input;
                }
            }
        } catch (IOException malformed) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        throw new DcException(DcErrorCode.INVALID_REQUEST);
    }

    private static boolean validKey(String key) {
        if (key == null || key.length() != 36) {
            return false;
        }
        try {
            var id = UUID.fromString(key);
            return id.version() == 7 && id.variant() == 2 && id.toString().equalsIgnoreCase(key);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Result<Void>> requestFailure(DcException failure) {
        return error(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result<Void>> responseFailure(ResponseStatusException failure) {
        return error(HttpStatus.valueOf(failure.getStatusCode().value()));
    }

    private static ResponseEntity<Result<Void>> error(HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.error(Integer.toString(status.value()), status.getReasonPhrase()));
    }
}
