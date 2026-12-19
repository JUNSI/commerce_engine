package com.deepcommerce.platform.trace;

import org.slf4j.MDC;

import java.util.Optional;
import java.util.UUID;

public class TraceContext {
    public static final String TRACE_ID_KEY = "traceId";
    public static final String CORRELATION_ID_KEY = "correlationId";
    public static final String TENANT_ID_KEY = "tenantId";
    public static final String RELEASE_ID_KEY = "releaseId";
    public static final String CHANNEL_KEY = "channel";
    public static final String STORE_CODE_KEY = "storeCode";
    public static final String BIZ_KEY = "bizKey";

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
