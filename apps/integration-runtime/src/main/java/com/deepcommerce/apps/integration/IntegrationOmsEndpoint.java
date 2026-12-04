package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.ExternalOperationResult;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationSource;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;

/** CE-to-Integration transport. The provider result is independent of the HTTP response status. */
@RestController
@RequestMapping("/internal/integration/oms/{connector}")
@ConditionalOnProperty(prefix = "ce.oms.internal", name = "enabled", havingValue = "true")
class IntegrationOmsEndpoint {
    private static final String CONTRACT = "X-CE-Oms-Operation";
    private static final int MAX_REQUEST_BYTES = 8192;
    private static final Set<String> HANDOFF_FIELDS = Set.of("requestReference", "orderReference");
    private static final Set<String> QUERY_FIELDS = Set.of("requestReference", "originalRequestReference", "externalOperationId");
    private final AdapterRegistry registry;
    private final IntegrationOmsAuthorization authorization;
    private final ObjectReader reader;

    IntegrationOmsEndpoint(AdapterRegistry registry, IntegrationOmsAuthorization authorization, ObjectMapper mapper) {
        this.registry = registry;
        this.authorization = authorization;
        reader = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    record Result(String tenantId, String connectorId, String requestReference, String originalRequestReference,
                  OperationStatus status, String externalOperationId, Instant observedAt, OperationSource source, String reasonCode) {}

    @PostMapping(path = "/handoffs", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result> handoff(@PathVariable("connector") String connector, HttpServletRequest request,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String bearer) {
        var scope = authorization.authorize(bearer, required(connector), IntegrationOmsAuthorization.Operation.HANDOFF);
        var input = read(request, HANDOFF_FIELDS);
        var operation = new OmsOperationRequest(scope, required(input.path("requestReference").textValue()),
                new OmsCommand.Handoff(required(input.path("orderReference").textValue())));
        return response(registry.operateOms(connector, operation), null);
    }

    @PostMapping(path = "/original-results", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result> query(@PathVariable("connector") String connector, HttpServletRequest request,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String bearer) {
        var scope = authorization.authorize(bearer, required(connector), IntegrationOmsAuthorization.Operation.QUERY);
        var input = read(request, QUERY_FIELDS);
        String original = required(input.path("originalRequestReference").textValue());
        String externalId = input.has("externalOperationId") ? required(input.path("externalOperationId").textValue()) : null;
        var operation = new OmsOperationRequest(scope, required(input.path("requestReference").textValue()),
                new OmsCommand.QueryOriginal(original, externalId));
        return response(registry.operateOms(connector, operation), original);
    }

    private JsonNode read(HttpServletRequest request, Set<String> fields) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length <= MAX_REQUEST_BYTES) {
                JsonNode input = reader.readValue(bytes);
                if (input != null && input.isObject()) {
                    input.fieldNames().forEachRemaining(name -> {
                        if (!fields.contains(name)) {
                            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                        }
                    });
                    return input;
                }
            }
        } catch (IOException malformed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static String required(String value) {
        if (!IntegrationOmsAuthorization.validIdentifier(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return value;
    }

    private static ResponseEntity<Result> response(ExternalOperationResult result, String original) {
        var request = result.request();
        var body = new Result(request.scope().tenantId(), request.scope().connectorId(), request.requestReference(), original,
                result.status(), result.externalOperationId(), result.observedAt(), result.source(), result.reasonCode());
        return ResponseEntity.ok().header(CONTRACT, "v1").cacheControl(CacheControl.noStore()).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> error(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).header(CONTRACT, "v1").cacheControl(CacheControl.noStore()).build();
    }
}
