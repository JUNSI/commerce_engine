package com.deepcommerce.apps.commerce.oms;

import com.deepcommerce.apps.commerce.oms.CommerceOmsCredentials.Operation;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Command;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Result;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Source;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Status;
import com.deepcommerce.platform.http.BoundedResponseBody;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Bounded, single-dispatch HTTP client for the Integration-owned OMS transport. */
@Component
class CommerceOmsTransport {
    private static final String CONTRACT = "X-CE-Oms-Operation";
    private static final List<String> COMMERCE_ROLES = List.of("commerce-api", "commerce-worker");
    private final URI origin;
    private final Duration deadline;
    private final ObjectProvider<CommerceOmsCredentials> credentials;
    private final ObjectMapper mapper;
    private final ObjectReader reader;
    private final boolean allowFixtureResults;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    CommerceOmsTransport(@Value("${ce.oms.integration.origin:}") String origin,
            @Value("${ce.oms.integration.deadline:8s}") String deadline, Environment environment,
            ObjectProvider<CommerceOmsCredentials> credentials, ObjectMapper mapper) {
        this.origin = origin(origin, environment);
        this.deadline = deadline(deadline);
        this.credentials = credentials;
        this.mapper = mapper;
        this.allowFixtureResults = IdentityEndpoint.isolatedTest(environment, COMMERCE_ROLES)
                && environment.getProperty("ce.oms.integration.allow-fixtures", Boolean.class, false);
        reader = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    Result handoff(Command command, String reference, String orderNumber) {
        var payload = mapper.createObjectNode().put("requestReference", reference).put("orderReference", orderNumber);
        return exchange(command, Operation.HANDOFF, "handoffs", reference, null, null, payload);
    }

    Result queryOriginal(Command command, String reference, String originalReference, String knownExternalId) {
        var payload = mapper.createObjectNode().put("requestReference", reference).put("originalRequestReference", originalReference);
        if (knownExternalId != null) {
            if (!validReference(knownExternalId)) {
                throw new IllegalArgumentException("Invalid external operation identifier");
            }
            payload.put("externalOperationId", knownExternalId);
        }
        return exchange(command, Operation.QUERY, "original-results", reference, originalReference, knownExternalId, payload);
    }

    private Result exchange(Command command, Operation operation, String path, String reference, String original,
            String knownExternalId, JsonNode payload) {
        if (origin == null || deadline == null) {
            return local(reference, original, Status.MISCONFIGURED, "INTEGRATION_ORIGIN_OR_DEADLINE_UNAVAILABLE");
        }
        final HttpRequest request;
        try {
            var provider = credentials.getIfUnique();
            String bearer = provider == null ? null : provider.authorization(command.scope(), command.connector(), operation).orElse(null);
            if (!validBearer(bearer)) {
                return local(reference, original, Status.MISCONFIGURED, "INTEGRATION_CREDENTIAL_NOT_CONFIGURED");
            }
            URI uri = origin.resolve("/internal/integration/oms/" + command.connector() + "/" + path);
            request = HttpRequest.newBuilder(uri).timeout(deadline).header("Authorization", bearer)
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(payload))).build();
        } catch (IOException | RuntimeException failure) {
            return local(reference, original, Status.UNAVAILABLE, "INTEGRATION_REQUEST_NOT_DISPATCHED");
        }

        final CompletableFuture<HttpResponse<byte[]>> pending;
        try {
            pending = http.sendAsync(request, ignored -> new BoundedResponseBody(32 * 1024));
        } catch (RuntimeException failure) {
            return uncertain(reference, original);
        }
        try {
            var response = pending.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
            return decode(command, response, reference, original, knownExternalId);
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            return uncertain(reference, original);
        } catch (TimeoutException timeout) {
            pending.cancel(true);
            return uncertain(reference, original);
        } catch (ExecutionException | CancellationException | IOException | IllegalArgumentException | DateTimeException failure) {
            return uncertain(reference, original);
        }
    }

    private Result decode(Command command, HttpResponse<byte[]> response, String reference, String original,
            String knownExternalId) throws IOException {
        if (!response.headers().allValues(CONTRACT).equals(List.of("v1"))) {
            return uncertain(reference, original);
        }
        switch (response.statusCode()) {
            case 400, 401, 403 -> { return local(reference, original, Status.MISCONFIGURED, "INTEGRATION_REFUSED_REQUEST"); }
            case 503 -> { return local(reference, original, Status.UNAVAILABLE, "INTEGRATION_AUTHORITY_UNAVAILABLE"); }
            case 200 -> { }
            default -> { return uncertain(reference, original); }
        }
        var type = response.headers().firstValue("Content-Type").map(MediaType::parseMediaType).orElse(null);
        if (type == null || !"application".equals(type.getType()) || !"json".equals(type.getSubtype())) {
            return uncertain(reference, original);
        }
        JsonNode body = reader.readValue(response.body());
        if (body == null || !body.isObject()
                || !command.scope().tenantId().value().equals(body.path("tenantId").textValue())
                || !command.connector().equals(body.path("connectorId").textValue())
                || !reference.equals(body.path("requestReference").textValue())
                || !matchesOptional(original, body.path("originalRequestReference"))) {
            return uncertain(reference, original);
        }
        var external = body.path("externalOperationId");
        String externalId = external.textValue();
        String reason = body.path("reasonCode").textValue();
        String reportedStatus = body.path("status").textValue();
        String reportedSource = body.path("source").textValue();
        String time = body.path("observedAt").textValue();
        if (!validReference(reason) || reportedStatus == null || reportedSource == null || time == null
                || (!external.isNull() && !external.isMissingNode() && !validReference(externalId))) {
            return uncertain(reference, original);
        }
        var status = Status.valueOf(reportedStatus);
        if ((status == Status.SUCCEEDED && externalId == null)
                || (knownExternalId != null && externalId != null && !knownExternalId.equals(externalId))) {
            return uncertain(reference, original);
        }
        var source = Source.valueOf(reportedSource);
        if ((source == Source.FIXTURE || source == Source.SIMULATED) && !allowFixtureResults) {
            return uncertain(reference, original);
        }
        return new Result(reference, original, status, externalId, source, Instant.parse(time), reason);
    }

    private static boolean matchesOptional(String expected, JsonNode actual) {
        return expected == null ? actual.isNull() || actual.isMissingNode() : expected.equals(actual.textValue());
    }

    private static Result uncertain(String reference, String original) {
        return local(reference, original, original == null ? Status.UNKNOWN : Status.UNAVAILABLE, "INTEGRATION_RESPONSE_UNCONFIRMED");
    }

    private static Result local(String reference, String original, Status status, String reason) {
        return new Result(reference, original, status, null, null, Instant.now(), reason);
    }

    private static boolean validReference(String value) {
        return value != null && !value.isBlank() && value.length() <= 512 && value.equals(value.strip())
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static boolean validBearer(String value) {
        return value != null && value.length() <= 16_384 && value.regionMatches(true, 0, "Bearer ", 0, 7)
                && !value.substring(7).isBlank() && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static URI origin(String value, Environment environment) {
        try {
            URI uri = IdentityEndpoint.requireTrustedUri(value, environment, COMMERCE_ROLES);
            return uri.getPath().isEmpty() || "/".equals(uri.getPath()) ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static Duration deadline(String value) {
        try {
            Duration timeout = DurationStyle.detectAndParse(value);
            return timeout.toMillis() < 1 ? null : timeout;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }
}
