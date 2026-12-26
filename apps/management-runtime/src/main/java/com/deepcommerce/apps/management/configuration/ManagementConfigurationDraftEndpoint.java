package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.regex.Pattern;

/** Verified operator access to the Management-owned draft workspace. */
@RestController
@Profile("management-api")
@RequestMapping("/internal/management/configuration-drafts")
@ConditionalOnProperty(prefix = "ce.configuration-drafts.http", name = "enabled", havingValue = "true")
class ManagementConfigurationDraftEndpoint {
    // Hibernate can report a schema-qualified constraint or H2's generated index name.
    private static final Pattern DRAFT_KEY = Pattern.compile(
            "(?i)^\"?(?:[a-z0-9_$]+\\.)?uk_config_draft_scope_key(?:_index_[a-z0-9]+(?= ON |$))?(?: ON |$)");
    private static final int MAX_DRAFT_BYTES = 8192;
    private final ManagementConfigurationDrafts drafts;
    private final ObjectMapper mapper;

    ManagementConfigurationDraftEndpoint(ManagementConfigurationDrafts drafts, ObjectMapper mapper) {
        this.drafts = drafts;
        this.mapper = mapper;
    }

    record Draft(long id, String key, String value, String description, long version) {
        static Draft from(ConfigEntry entry) {
            return new Draft(entry.getId(), entry.getConfigKey(), entry.getConfigValue(), entry.getDescription(), entry.getVersion());
        }
    }

    record Create(String key, String value, String description) {}
    record Update(JsonNode expectedVersion, String value, String description) {}

    @GetMapping
    ResponseEntity<Result<PageResult<Draft>>> list(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        requireAdmin(channel);
        if (page < 0 || size < 1 || size > 200) {
            throw invalid();
        }
        var pageRequest = PageRequest.of(page, size, Sort.by("configKey", "id"));
        return result(HttpStatus.OK, PageResult.of(drafts.pageActiveDrafts(authorization, pageRequest).map(Draft::from)));
    }

    @GetMapping("/{id}")
    ResponseEntity<Result<Draft>> detail(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, @PathVariable("id") long id) {
        requireAdmin(channel);
        requirePositive(id);
        return result(HttpStatus.OK, Draft.from(drafts.findActiveDraft(authorization, id)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Draft>> create(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, HttpServletRequest request) {
        requireAdmin(channel);
        var command = body(request, Create.class);
        if (command.value() == null) {
            throw invalid();
        }
        return result(HttpStatus.CREATED, Draft.from(
                drafts.createActiveDraft(authorization, command.key(), command.value(), command.description())));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Draft>> update(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, @PathVariable("id") long id,
            HttpServletRequest request) {
        requireAdmin(channel);
        requirePositive(id);
        var command = body(request, Update.class);
        JsonNode version = command.expectedVersion();
        if (version == null || !version.isIntegralNumber() || !version.canConvertToLong()
                || version.longValue() < 0 || command.value() == null) {
            throw invalid();
        }
        return result(HttpStatus.OK, Draft.from(drafts.updateActiveDraft(
                authorization, id, version.longValue(), command.value(), command.description())));
    }

    private <T> T body(HttpServletRequest request, Class<T> type) {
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

    private static void requireAdmin(String channel) {
        if (!"ADMIN".equals(channel)) {
            throw invalid();
        }
    }

    private static void requirePositive(long id) {
        if (id <= 0) {
            throw invalid();
        }
    }

    private static DcException invalid() {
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

    private static <T> ResponseEntity<Result<T>> result(HttpStatus status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.ok(value, TraceContext.getOrCreate()));
    }

    private static ResponseEntity<Result<Void>> error(HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Result.error(Integer.toString(status.value()), HttpStatus.valueOf(status.value()).getReasonPhrase()));
    }
}
