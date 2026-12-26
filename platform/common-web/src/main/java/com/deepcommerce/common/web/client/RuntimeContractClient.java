package com.deepcommerce.common.web.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;

/**
 * Typed JSON client for Runtime-to-Runtime and BFF-to-Runtime HTTP calls.
 *
 * <p>Wraps {@link InternalHttpClient} with standard envelope decoding ({@code Result<T>}),
 * stable error decoding ({@code Error}), typed exceptions, and consistent transport failure
 * mapping so callers never need to parse raw JSON maps or ignore non-2xx responses.</p>
 */
public final class RuntimeContractClient {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private RuntimeContractClient() {
    }

    public static final class RuntimeContractException extends RuntimeException {
        private final int status;
        private final String code;
        private final String traceId;
        private final boolean retryable;
        private final JsonNode details;

        public RuntimeContractException(int status, String code, String message, String traceId,
                                        boolean retryable, JsonNode details, Throwable cause) {
            super(message, cause);
            this.status = status;
            this.code = code == null || code.isBlank() ? String.valueOf(status) : code;
            this.traceId = traceId;
            this.retryable = retryable;
            this.details = details;
        }

        public int getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }

        public String getTraceId() {
            return traceId;
        }

        public boolean isRetryable() {
            return retryable;
        }

        public JsonNode getDetails() {
            return details;
        }
    }

    public static <T> T get(String url, Map<String, String> headers, Duration timeout, Class<T> dataType) {
        return execute("GET", url, null, headers, timeout, MAPPER.constructType(dataType));
    }

    public static <T> T get(String url, Map<String, String> headers, Duration timeout, TypeReference<T> dataType) {
        return execute("GET", url, null, headers, timeout,
                MAPPER.getTypeFactory().constructType(dataType.getType()));
    }

    public static <T> T postJson(String url, String jsonBody, Map<String, String> headers,
                                 Duration timeout, Class<T> dataType) {
        return execute("POST", url, jsonBody, headers, timeout, MAPPER.constructType(dataType));
    }

    public static <T> T postJson(String url, String jsonBody, Map<String, String> headers,
                                 Duration timeout, TypeReference<T> dataType) {
        return execute("POST", url, jsonBody, headers, timeout,
                MAPPER.getTypeFactory().constructType(dataType.getType()));
    }

    private static <T> T execute(String method, String url, String body, Map<String, String> headers,
                                 Duration timeout, JavaType targetType) {
        InternalHttpClient.Response response;
        try {
            response = "POST".equals(method)
                    ? InternalHttpClient.postJson(url, body, headers, timeout)
                    : InternalHttpClient.get(url, headers, timeout);
        } catch (InternalHttpClient.InternalHttpException e) {
            String code = e.isTimeout() ? "INTERNAL_TIMEOUT" : "INTERNAL_TRANSPORT_ERROR";
            throw new RuntimeContractException(0, code, e.getMessage(), null, true, null, e);
        }
        if (response == null) {
            throw new RuntimeContractException(0, "EMPTY_RESPONSE", "Empty response from runtime service",
                    null, true, null, null);
        }
        if (response.status() < 200 || response.status() >= 300) {
            throw decodeError(response.status(), response.body());
        }
        return decodeData(response.body(), targetType);
    }

    static <T> T decodeData(String body, JavaType targetType) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = MAPPER.readTree(body);
            JsonNode payload = root;
            if (root != null && root.isObject() && root.has("code") && root.has("message")
                    && (root.has("data") || root.has("traceId") || root.has("timestamp"))) {
                payload = root.get("data");
            }
            if (payload == null || payload.isNull()) {
                return null;
            }
            return MAPPER.convertValue(payload, targetType);
        } catch (JsonProcessingException e) {
            throw new RuntimeContractException(502, "INVALID_RESPONSE", "Runtime returned invalid JSON",
                    null, true, null, e);
        } catch (IllegalArgumentException e) {
            throw new RuntimeContractException(502, "INVALID_RESPONSE", "Runtime response did not match contract",
                    null, true, null, e);
        }
    }

    static RuntimeContractException decodeError(int status, String body) {
        String code = String.valueOf(status);
        String message = "Runtime request failed with HTTP " + status;
        String traceId = null;
        JsonNode details = null;
        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = MAPPER.readTree(body);
                if (root != null && root.isObject()) {
                    code = text(root.get("code"), code);
                    message = text(root.get("message"), message);
                    traceId = textOrNull(root.get("traceId"));
                    details = root.get("errors") != null ? root.get("errors") : root.get("data");
                }
            } catch (JsonProcessingException ignored) {
                // Keep HTTP fallback code/message when response is not JSON.
            }
        }
        boolean retryable = status == 408 || status == 425 || status == 429 || status >= 500;
        return new RuntimeContractException(status, code, message, traceId, retryable, details, null);
    }

    private static String text(JsonNode node, String fallback) {
        String value = textOrNull(node);
        return value == null ? fallback : value;
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText("");
        return value.isBlank() ? null : value;
    }
}
