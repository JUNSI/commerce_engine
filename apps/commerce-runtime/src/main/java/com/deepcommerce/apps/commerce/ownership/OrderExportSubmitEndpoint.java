package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.order.domain.ownership.OrderReportFilter.Column;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;

/** Private admission accepts only an independently authorized submission identity. */
@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.order-export.submit", name = "enabled", havingValue = "true")
class OrderExportSubmitEndpoint {
    private static final String CONTRACT = "X-CE-Order-Export-Submit";
    private static final int MAX_REQUEST_BYTES = 32 * 1024;
    private static final Set<String> REQUEST_FIELDS = Set.of("entityType", "filter", "columns");
    private static final Set<String> FILTER_FIELDS = Set.of("orderNumber", "status", "customerId", "createdFrom", "createdBefore");
    private final CommerceIdentityVerifier identities;
    private final ServiceScopeGrants grants;
    private final CommerceOrderExportJobs jobs;
    private final ObjectReader reader;

    OrderExportSubmitEndpoint(CommerceIdentityVerifier identities, Environment environment, CommerceOrderExportJobs jobs,
            ObjectMapper mapper) {
        this.identities = identities;
        this.jobs = jobs;
        grants = ServiceScopeGrants.load(environment, "ce.order-export.submit");
        reader = mapper.readerFor(Submission.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    record Submission(String operator, JsonNode request) {}
    record Receipt(String jobNumber) {}

    @PostMapping(path = "/internal/commerce/order-export-jobs/submit", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Receipt> submit(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestParam("tenant") String tenant, @RequestParam("maison") String maison,
            @RequestParam("market") String market, @RequestParam("seller") String seller,
            HttpServletRequest request) {
        TransactionScope scope;
        try {
            scope = new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market), new SellingLegalEntityId(seller));
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
        var caller = identities.authenticateExportSubmit(authorization, scope);
        if (!grants.allows(caller, scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var input = read(request);
        if (!caller.exportOperator().equals(input.operator())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        long id = jobs.submitIdempotently(caller, scope, filter(input.request()), key);
        var receipt = new Receipt(jobs.status(caller, scope, id).jobNumber());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(CONTRACT, "v1").body(receipt);
    }

    private Submission read(HttpServletRequest request) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length <= MAX_REQUEST_BYTES) {
                Submission input = reader.readValue(bytes);
                if (input != null) {
                    return input;
                }
            }
        } catch (IOException malformed) {
            throw invalid();
        }
        throw invalid();
    }

    private static OrderReportFilter filter(JsonNode input) {
        requireFields(input, REQUEST_FIELDS);
        String entity = text(input, "entityType");
        if (!"orders".equals(entity)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
        }
        var filters = input.get("filter");
        if (filters != null) {
            requireFields(filters, FILTER_FIELDS);
        }
        var columns = new ArrayList<Column>();
        var requested = input.get("columns");
        if (requested == null) {
            columns.addAll(OrderReportFilter.DEFAULT_COLUMNS);
        } else {
            if (!requested.isArray() || requested.isEmpty() || requested.size() > Column.values().length) {
                throw invalid();
            }
            for (JsonNode item : requested) {
                var column = Arrays.stream(Column.values()).filter(value -> value.heading().equals(item.textValue()))
                        .findFirst().orElseThrow(OrderExportSubmitEndpoint::invalid);
                if (columns.contains(column)) {
                    throw invalid();
                }
                columns.add(column);
            }
        }
        if (filters == null) {
            return new OrderReportFilter(null, null, null, null, null, columns);
        }
        var customer = filters.get("customerId");
        if (customer != null && (!customer.isIntegralNumber() || !customer.canConvertToLong())) {
            throw invalid();
        }
        return new OrderReportFilter(text(filters, "orderNumber"), text(filters, "status"),
                customer == null ? null : customer.longValue(), instant(filters, "createdFrom"), instant(filters, "createdBefore"), columns);
    }

    private static void requireFields(JsonNode value, Set<String> allowed) {
        if (value == null || !value.isObject()) {
            throw invalid();
        }
        value.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                throw invalid();
            }
        });
    }

    private static String text(JsonNode parent, String field) {
        var value = parent.get(field);
        if (value == null) {
            return null;
        }
        if (!value.isTextual() || value.textValue().length() > 128) {
            throw invalid();
        }
        return value.textValue();
    }

    private static Instant instant(JsonNode parent, String field) {
        String input = text(parent, field);
        try {
            return input == null ? null : Instant.parse(input);
        } catch (DateTimeParseException malformed) {
            throw invalid();
        }
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> requestFailure(DcException failure) {
        return response(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> responseFailure(ResponseStatusException failure) {
        return response(failure.getStatusCode());
    }

    private static ResponseEntity<Void> response(org.springframework.http.HttpStatusCode status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).header(CONTRACT, "v1").build();
    }

    private static DcException invalid() {
        return new DcException(DcErrorCode.INVALID_REQUEST);
    }
}
