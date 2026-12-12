package com.deepcommerce.order.infrastructure.checkout;

import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Sends legacy create requests to the Commerce writer without local retries or writes. */
@Component
public class OrderCheckoutForwarder {
    public record Reply(int status, JsonNode body) {}

    private final boolean enabled;
    private final URI target;
    private final ObjectMapper mapper;
    private final HttpClient client;

    public OrderCheckoutForwarder(Environment environment, ObjectMapper mapper) {
        this.enabled = environment.getProperty("ce.order.checkout-cutover.enabled", Boolean.class, false);
        this.mapper = mapper;
        var base = environment.getProperty("ce.order.checkout-cutover.commerce-origin");
        if (enabled && base != null && !base.isBlank()) {
            URI origin = IdentityEndpoint.requireTrustedUri(base, environment);
            if (!origin.getPath().isEmpty() && !"/".equals(origin.getPath())) {
                throw new IllegalArgumentException("Checkout cutover origin cannot include a path");
            }
            target = origin.resolve("/internal/commerce/checkout/orders");
            client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        } else {
            target = null;
            client = null;
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public Reply create(String authorization, String key, String channel, Map<String, Object> body) {
        if (authorization == null || authorization.isBlank()) return error(401, "DC-AUTH-001", "Authentication required");
        if (key == null || key.isBlank() || channel == null || channel.isBlank()) {
            return error(400, "DC-COM-001", "Invalid request");
        }
        if (target == null) return unavailable();
        try {
            var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(8))
                    .header("Authorization", authorization).header("Idempotency-Key", key).header("X-Channel", channel)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status != 201 && status != 400 && status != 401 && status != 403 && status != 409 && status != 422) {
                return unavailable();
            }
            var value = mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(response.body());
            return value == null || !value.isObject() ? unavailable() : new Reply(status, value);
        } catch (JsonProcessingException | IllegalArgumentException invalid) {
            return unavailable();
        } catch (IOException failure) {
            return unavailable();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return unavailable();
        }
    }

    private Reply unavailable() {
        return error(503, "DC-COM-004", "Checkout temporarily unavailable");
    }

    private Reply error(int status, String code, String message) {
        return new Reply(status, mapper.createObjectNode().put("code", code).put("message", message)
                .put("timestamp", System.currentTimeMillis()));
    }
}
