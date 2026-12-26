package com.deepcommerce.platform.trace;

import org.slf4j.MDC;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TraceContext {
    public static final String TRACE_ID_KEY = "traceId";
    public static final String CORRELATION_ID_KEY = "correlationId";
    public static final String TENANT_ID_KEY = "tenantId";
    public static final String RELEASE_ID_KEY = "releaseId";
    public static final String CHANNEL_KEY = "channel";
    public static final String STORE_CODE_KEY = "storeCode";
    public static final String BIZ_KEY = "bizKey";
    public static final String TRACEPARENT_HEADER = "traceparent";
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private static final Pattern TRACEPARENT = Pattern.compile(
        "^[0-9a-fA-F]{2}-([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-[0-9a-fA-F]{2}$");
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    public static String getOrCreate() {
        String traceId = MDC.get(TRACE_ID_KEY);
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
            MDC.put(TRACE_ID_KEY, traceId);
        }
        return traceId;
    }

    public static Optional<String> getTraceId() {
        return Optional.ofNullable(MDC.get(TRACE_ID_KEY));
    }

    public static Optional<String> getCorrelationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID_KEY));
    }

    public static Optional<String> getTenantId() {
        return Optional.ofNullable(MDC.get(TENANT_ID_KEY));
    }

    public static Optional<String> getReleaseId() {
        return Optional.ofNullable(MDC.get(RELEASE_ID_KEY));
    }

    public static Optional<String> getChannel() {
        return Optional.ofNullable(MDC.get(CHANNEL_KEY));
    }

    public static Optional<String> getStoreCode() {
        return Optional.ofNullable(MDC.get(STORE_CODE_KEY));
    }

    public static Optional<String> getBizKey() {
        return Optional.ofNullable(MDC.get(BIZ_KEY));
    }

    public static void setTraceId(String traceId) {
        MDC.put(TRACE_ID_KEY, traceId);
    }

    public static void setCorrelationId(String correlationId) {
        MDC.put(CORRELATION_ID_KEY, correlationId);
    }

    public static void setTenantId(String tenantId) {
        MDC.put(TENANT_ID_KEY, tenantId);
    }

    public static void setReleaseId(String releaseId) {
        MDC.put(RELEASE_ID_KEY, releaseId);
    }

    public static void setChannel(String channel) {
        MDC.put(CHANNEL_KEY, channel);
    }

    public static void setStoreCode(String storeCode) {
        MDC.put(STORE_CODE_KEY, storeCode);
    }

    public static void setBizKey(String bizKey) {
        MDC.put(BIZ_KEY, bizKey);
    }

    public static void set(String traceId) {
        MDC.put(TRACE_ID_KEY, traceId);
    }

    /**
     * Parses an incoming W3C traceparent (or legacy X-Trace-Id) and binds it to the
     * current request thread. Invalid or missing values fall back to a new trace id.
     */
    public static String captureIncoming(String traceparent, String legacyTraceId) {
        String traceId = parseTraceparent(traceparent);
        if (traceId == null && legacyTraceId != null && SAFE_TRACE_ID.matcher(legacyTraceId.trim()).matches()) {
            traceId = legacyTraceId.trim();
        }
        if (traceId == null) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        MDC.put(TRACE_ID_KEY, traceId);
        return traceId;
    }

    /** Returns this thread's trace id in W3C traceparent form for outbound propagation. */
    public static String traceparent() {
        String traceId = getOrCreate().toLowerCase();
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + traceId + "-" + spanId + "-01";
    }

    /** Returns the legacy X-Trace-Id value for outbound propagation. */
    public static String traceIdHeader() {
        return getOrCreate();
    }

    public static String parseTraceparent(String traceparent) {
        if (traceparent == null || traceparent.isBlank()) {
            return null;
        }
        Matcher matcher = TRACEPARENT.matcher(traceparent.trim());
        if (!matcher.matches()) {
            return null;
        }
        String traceId = matcher.group(1).toLowerCase();
        if (traceId.chars().allMatch(c -> c == '0')) {
            return null;
        }
        return traceId;
    }

    public static void clearScope() {
        MDC.remove(TENANT_ID_KEY);
        MDC.remove(RELEASE_ID_KEY);
        MDC.remove(CHANNEL_KEY);
        MDC.remove(STORE_CODE_KEY);
        MDC.remove(BIZ_KEY);
    }

    public static void clear() {
        MDC.remove(TRACE_ID_KEY);
        MDC.remove(CORRELATION_ID_KEY);
        MDC.remove(TENANT_ID_KEY);
        MDC.remove(RELEASE_ID_KEY);
        MDC.remove(CHANNEL_KEY);
        MDC.remove(STORE_CODE_KEY);
        MDC.remove(BIZ_KEY);
    }
}
