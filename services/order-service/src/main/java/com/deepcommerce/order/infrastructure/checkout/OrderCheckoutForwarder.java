package com.deepcommerce.order.infrastructure.checkout;

import com.deepcommerce.platform.http.BoundedResponseBody;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/** Routes legacy checkout creates and detail reads to Commerce without a local fallback. */
@Component
public class OrderCheckoutForwarder {
    private static final Duration DEADLINE = Duration.ofSeconds(8);
    public static final int MAX_BODY_BYTES = 64 * 1024;
    public record Reply(int status, JsonNode body) {}

    private final boolean enabled;
    private final URI origin;
    private final ObjectMapper mapper;
    private final HttpClient client;

    public OrderCheckoutForwarder(Environment environment, ObjectMapper mapper) {
        this.enabled = environment.getProperty("ce.order.checkout-cutover.enabled", Boolean.class, false);
        this.mapper = mapper;
        var base = environment.getProperty("ce.order.checkout-cutover.commerce-origin");
        if (enabled && base != null && !base.isBlank()) {
            URI configured = IdentityEndpoint.requireTrustedUri(base, environment);
            if (!configured.getPath().isEmpty() && !"/".equals(configured.getPath())) {
                throw new IllegalArgumentException("Checkout cutover origin cannot include a path");
            }
            origin = configured;
            client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                    .followRedirects(HttpClient.Redirect.NEVER).build();
        } else {
            origin = null;
            client = null;
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public Reply create(String authorization, String key, String channel, Map<String, Object> body) {
        try {
            return create(authorization, key, channel, mapper.writeValueAsBytes(body));
        } catch (JsonProcessingException failure) {
            return error(400, "DC-COM-001", "Invalid request");
        }
    }

    public Reply create(String authorization, String key, String channel, byte[] body) {
        if (authorization == null || authorization.isBlank()) return error(401, "DC-AUTH-001", "Authentication required");
        if (key == null || key.isBlank() || channel == null || channel.isBlank() || body.length > MAX_BODY_BYTES) {
            return error(400, "DC-COM-001", "Invalid request");
        }
        if (origin == null) return unavailable();
        final HttpRequest request;
        try {
            request = HttpRequest.newBuilder(origin.resolve("/internal/commerce/checkout/orders")).timeout(DEADLINE)
                    .header("Authorization", authorization).header("Idempotency-Key", key).header("X-Channel", channel)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        } catch (IllegalArgumentException invalid) {
            return error(400, "DC-COM-001", "Invalid request");
        }

        return exchange(request, 201, value -> accepted(value, channel));
    }

    public Reply read(String authorization, CheckoutOrderReference reference) {
        if (authorization == null || authorization.isBlank()) return error(401, "DC-AUTH-001", "Authentication required");
        if (origin == null) return unavailable();
        final HttpRequest request;
        try {
            var target = origin.resolve("/internal/commerce/checkout/orders/" + reference.kind() + "/" + reference.value());
            request = HttpRequest.newBuilder(target).timeout(DEADLINE).header("Authorization", authorization).GET().build();
        } catch (IllegalArgumentException invalid) {
            return error(400, "DC-COM-001", "Invalid request");
        }
        return exchange(request, 200, value -> detail(value, reference));
    }

    private Reply exchange(HttpRequest request, int success, Predicate<JsonNode> validateSuccess) {
        var exchange = client.sendAsync(request, ignored -> new BoundedResponseBody(MAX_BODY_BYTES));
        try {
            var response = exchange.get(DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
            int status = response.statusCode();
            if (status != success && status != 400 && status != 401 && status != 403 && status != 404
                    && status != 409 && status != 422) {
                return unavailable();
            }
            JsonNode value = mapper.readerFor(JsonNode.class)
                    .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(response.body());
            boolean valid = status == success ? validateSuccess.test(value) : recognizedError(value);
            return valid ? new Reply(status, value) : unavailable();
        } catch (java.io.IOException | ExecutionException | CancellationException failure) {
            return unavailable();
        } catch (TimeoutException timeout) {
            exchange.cancel(true);
            return unavailable();
        } catch (InterruptedException interrupted) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            return unavailable();
        }
    }

    private static boolean accepted(JsonNode response, String channel) {
        if (!orderEnvelope(response)) return false;
        var order = response.path("data");
        return order.size() == 8 && "DRAFT".equals(order.path("status").textValue())
                && channel.equals(order.path("channel").textValue());
    }

    private static boolean detail(JsonNode response, CheckoutOrderReference reference) {
        if (!orderEnvelope(response)) return false;
        var order = response.path("data");
        boolean matches = switch (reference.kind()) {
            case ID -> reference.id() == order.path("id").longValue();
            case NUMBER -> reference.value().equals(order.path("orderNo").textValue());
        };
        var items = order.path("items");
        return matches && order.size() == 11 && items.isArray() && items.size() <= 200
                && order.path("draftOrder").isBoolean()
                && (order.path("createdAt").isNull() || order.path("createdAt").isTextual())
                && java.util.stream.StreamSupport.stream(items.spliterator(), false).allMatch(OrderCheckoutForwarder::detailLine);
    }

    private static boolean detailLine(JsonNode item) {
        var line = item.path("lineId");
        var qty = item.path("qty");
        return item.isObject() && item.size() == 7
                && line.isIntegralNumber() && line.canConvertToInt() && line.intValue() > 0
                && qty.isIntegralNumber() && qty.canConvertToInt() && qty.intValue() > 0
                && item.path("skuId").isTextual()
                && (item.path("skuNameSnapshot").isNull() || item.path("skuNameSnapshot").isTextual())
                && money(item.path("priceSnapshot")) && money(item.path("lineTotal"))
                && currency(item.path("currency"));
    }

    private static boolean orderEnvelope(JsonNode response) {
        if (response == null || !response.isObject() || response.size() != 1) return false;
        var order = response.path("data");
        var number = order.path("orderNo").textValue();
        return order.isObject() && positiveLong(order.path("id"))
                && number != null && !number.isBlank() && number.length() <= 32
                && order.path("status").isTextual() && !order.path("status").asText().isBlank()
                && order.path("channel").isTextual() && !order.path("channel").asText().isBlank()
                && positiveLong(order.path("customerId")) && money(order.path("totalAmount")) && currency(order.path("currency"))
                && order.path("version").isIntegralNumber() && order.path("version").canConvertToLong()
                && order.path("version").longValue() >= 0;
    }

    private static boolean money(JsonNode amount) {
        return amount.isNumber() && amount.decimalValue().signum() >= 0 && amount.decimalValue().stripTrailingZeros().scale() <= 2
                && amount.decimalValue().compareTo(new java.math.BigDecimal("9999999999999999.99")) <= 0;
    }

    private static boolean currency(JsonNode currency) {
        return currency.isTextual() && currency.asText().matches("[A-Z]{3}");
    }

    private static boolean positiveLong(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong() && value.longValue() > 0;
    }

    private static boolean recognizedError(JsonNode response) {
        return response != null && response.isObject() && response.path("code").isTextual()
                && response.path("message").isTextual() && response.path("timestamp").isIntegralNumber();
    }

    private Reply unavailable() {
        return error(503, "DC-COM-004", "Checkout temporarily unavailable");
    }

    private Reply error(int status, String code, String message) {
        return new Reply(status, mapper.createObjectNode().put("code", code).put("message", message)
                .put("timestamp", System.currentTimeMillis()));
    }
}
