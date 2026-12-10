package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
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
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;

/** Private CE ingress for observations verified by the delegated Integration service. */
@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = CommerceOrderLogisticsEndpoint.SETTINGS, name = "enabled", havingValue = "true")
class CommerceOrderLogisticsEndpoint {
    static final String SETTINGS = "ce.order-logistics.ingress";
    private static final int MAX_BODY_BYTES = 4096;
    private static final Set<String> FIELDS = Set.of("eventId", "orderNumber", "shipmentId", "carrier", "kind", "occurredAt");
    private final CommerceIdentityVerifier identities;
    private final ServiceScopeGrants grants;
    private final CommerceOrderLogistics logistics;
    private final ObjectReader reader;

    CommerceOrderLogisticsEndpoint(CommerceIdentityVerifier identities, CommerceOrderLogistics logistics,
                                  Environment environment, ObjectMapper mapper) {
        this.identities = identities;
        this.grants = ServiceScopeGrants.load(environment, SETTINGS);
        this.logistics = logistics;
        this.reader = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @PostMapping(path = "/internal/commerce/order-logistics/{id}/observations", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> record(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                @PathVariable("id") long id, @RequestParam MultiValueMap<String, String> parameters,
                                HttpServletRequest request) {
        var scope = new TransactionScope(new TenantId(scopeField(parameters, "tenant")),
                new MaisonId(scopeField(parameters, "maison")), new MarketId(scopeField(parameters, "market")),
                new SellingLegalEntityId(scopeField(parameters, "seller")));
        var caller = identities.authenticate(authorization, scope.tenantId(), CommerceIdentityVerifier.Kind.SERVICE);
        if (!grants.allows(caller, scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (id <= 0) {
            throw invalid();
        }
        var body = read(request);
        String orderNumber = text(body, "orderNumber", 32, false);
        var observation = new CommerceOrderLogistics.Observation(
                ScopedCommandReceipts.requestId(text(body, "eventId", 36, false)).toString(),
                text(body, "shipmentId", 128, false), text(body, "carrier", 64, true),
                CommerceOrderLogistics.Kind.valueOf(text(body, "kind", 16, false)),
                time(text(body, "occurredAt", 40, false)));
        logistics.record(caller, scope, id, orderNumber, observation);
        return response(HttpStatus.NO_CONTENT);
    }

    private JsonNode read(HttpServletRequest request) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length <= MAX_BODY_BYTES) {
                JsonNode body = reader.readValue(bytes);
                if (body != null && body.isObject()) {
                    var fields = body.fieldNames();
                    while (fields.hasNext()) {
                        if (!FIELDS.contains(fields.next())) {
                            throw invalid();
                        }
                    }
                    return body;
                }
            }
        } catch (IOException malformed) {
            throw invalid();
        }
        throw invalid();
    }

    private static String scopeField(MultiValueMap<String, String> query, String name) {
        var values = query.get(name);
        if (values == null || values.size() != 1) {
            throw invalid();
        }
        return identifier(values.get(0), 64);
    }

    private static String text(JsonNode body, String field, int max, boolean optional) {
        var node = body.path(field);
        if (optional && (node.isNull() || node.isMissingNode())) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalid();
        }
        return identifier(node.textValue(), max);
    }

    private static String identifier(String value, int max) {
        if (value.isBlank() || !value.equals(value.strip()) || value.codePointCount(0, value.length()) > max
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid();
        }
        return value;
    }

    private static LocalDateTime time(String value) {
        var utc = LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
        if (utc.getYear() < 1000 || utc.getYear() > 9999 || utc.getNano() % 1000 != 0) {
            throw invalid();
        }
        return utc;
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Void> refused(DcException failure) {
        return response(switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            case ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        });
    }

    @ExceptionHandler({IllegalArgumentException.class, DateTimeException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Void> malformed() {
        return response(HttpStatus.BAD_REQUEST);
    }

    private static DcException invalid() {
        return new DcException(DcErrorCode.INVALID_REQUEST);
    }

    private static ResponseEntity<Void> response(HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }
}
