package com.deepcommerce.platform.cloudevents;

import com.deepcommerce.platform.trace.TraceContext;
import io.cloudevents.CloudEvent;
import io.cloudevents.CloudEventExtensions;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.v1.CloudEventV1;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Utility for building CloudEvents with mandatory Deep Commerce extension attributes.
 *
 * <p>Required extensions:
 * <ul>
 *   <li><b>traceid</b> — W3C trace-id from {@link TraceContext}</li>
 *   <li><b>correlationid</b> — business correlation id</li>
 *   <li><b>sourceservice</b> — emitting service name (e.g. order-service)</li>
 *   <li><b>tenantid</b> — tenant / brand scope (default "default")</li>
 *   <li><b>datacontenttype</b> — always application/json</li>
 * </ul>
 */
public final class CloudEventUtils {

    public static final String EXT_TRACE_ID = "traceid";
    public static final String EXT_CORRELATION_ID = "correlationid";
    public static final String EXT_SOURCE_SERVICE = "sourceservice";
    public static final String EXT_TENANT_ID = "tenantid";
    public static final String EXT_EVENT_VERSION = "eventversion";
    public static final String EXT_AGGREGATE_VERSION = "aggregateversion";
    public static final String EXT_CHANNEL = "channel";
    public static final String EXT_STORE_CODE = "storecode";
    public static final String EXT_BIZ_KEY = "bizkey";
    public static final String EXT_DATA_URL = "dataurl";

    /** Max CloudEvent payload size before switching to OSS dataurl (256KB). */
    public static final int MAX_INLINE_PAYLOAD_BYTES = 256 * 1024;

    private CloudEventUtils() {
    }

    /**
     * Build a CloudEvent with Deep Commerce mandatory extensions.
     * If payload exceeds {@link #MAX_INLINE_PAYLOAD_BYTES}, caller must use
     * {@link #buildWithDataUrl} after uploading to OSS.
     */
    public static CloudEvent build(
            String sourceService,
            String eventType,
            String aggregateType,
            String aggregateId,
            byte[] data,
            String eventVersion,
            Long aggregateVersion,
            String eventId) {
        return build(sourceService, eventType, aggregateType, aggregateId, data, eventVersion,
            aggregateVersion, eventId,
            TraceContext.getTenantId().orElse("default"),
            TraceContext.getTraceId().orElse(null),
            TraceContext.getCorrelationId().orElse(null),
            TraceContext.getChannel().orElse(null),
            TraceContext.getStoreCode().orElse(null),
            TraceContext.getBizKey().orElse(null));
    }

    public static CloudEvent build(
            String sourceService,
            String eventType,
            String aggregateType,
            String aggregateId,
            byte[] data,
            String eventVersion,
            Long aggregateVersion,
            String eventId,
            String tenantId,
            String traceId,
            String correlationId,
            String channel,
            String storeCode,
            String bizKey) {

        if (data != null && data.length > MAX_INLINE_PAYLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "Payload exceeds " + MAX_INLINE_PAYLOAD_BYTES + " bytes (" + data.length
                            + "). Use buildWithDataUrl() after uploading to OSS.");
        }

        CloudEventBuilder builder = CloudEventBuilder.v1()
                .withId(eventId != null && !eventId.isBlank() ? eventId : UUID.randomUUID().toString())
                .withSource(URI.create("/" + aggregateType))
                .withType(eventType)
                .withTime(OffsetDateTime.now())
                .withData("application/json", data)
                .withExtension(EXT_SOURCE_SERVICE, sourceService)
                .withExtension(EXT_TENANT_ID, tenantId != null && !tenantId.isBlank() ? tenantId : "default")
                .withExtension(EXT_EVENT_VERSION, eventVersion != null ? eventVersion : "1.0");

        if (traceId != null && !traceId.isBlank()) builder.withExtension(EXT_TRACE_ID, traceId);
        if (correlationId != null && !correlationId.isBlank()) builder.withExtension(EXT_CORRELATION_ID, correlationId);
        if (channel != null && !channel.isBlank()) builder.withExtension(EXT_CHANNEL, channel);
        if (storeCode != null && !storeCode.isBlank()) builder.withExtension(EXT_STORE_CODE, storeCode);
        if (bizKey != null && !bizKey.isBlank()) builder.withExtension(EXT_BIZ_KEY, bizKey);
        if (aggregateVersion != null) {
            builder.withExtension(EXT_AGGREGATE_VERSION, aggregateVersion.toString());
        }

        return builder.build();
    }

    /**
     * Build a CloudEvent referencing large payload via OSS dataurl.
     * The data body is omitted; consumers fetch from the provided URL.
     */
    public static CloudEvent buildWithDataUrl(
            String sourceService,
            String eventType,
            String aggregateType,
            String aggregateId,
            String dataUrl,
            String eventVersion,
            Long aggregateVersion) {

        CloudEventBuilder builder = CloudEventBuilder.v1()
                .withId(UUID.randomUUID().toString())
                .withSource(URI.create("/" + aggregateType))
                .withType(eventType)
                .withTime(OffsetDateTime.now())
                .withExtension(EXT_SOURCE_SERVICE, sourceService)
                .withExtension(EXT_TENANT_ID, TraceContext.getTenantId().orElse("default"))
                .withExtension(EXT_EVENT_VERSION, eventVersion != null ? eventVersion : "1.0")
                .withExtension(EXT_DATA_URL, dataUrl);

        TraceContext.getTraceId().ifPresent(tid -> builder.withExtension(EXT_TRACE_ID, tid));
        TraceContext.getCorrelationId().ifPresent(cid -> builder.withExtension(EXT_CORRELATION_ID, cid));
        TraceContext.getChannel().ifPresent(ch -> builder.withExtension(EXT_CHANNEL, ch));
        TraceContext.getStoreCode().ifPresent(sc -> builder.withExtension(EXT_STORE_CODE, sc));
        TraceContext.getBizKey().ifPresent(bk -> builder.withExtension(EXT_BIZ_KEY, bk));
        if (aggregateVersion != null) {
            builder.withExtension(EXT_AGGREGATE_VERSION, aggregateVersion.toString());
        }

        return builder.build();
    }

    public static CloudEvent build(
            String sourceService,
            String eventType,
            String aggregateType,
            String aggregateId,
            byte[] data,
            String eventVersion,
            Long aggregateVersion) {
        return build(sourceService, eventType, aggregateType, aggregateId, data, eventVersion, aggregateVersion, null);
    }

    public static CloudEvent build(String sourceService, String eventType, String aggregateType, String aggregateId, byte[] data) {
        return build(sourceService, eventType, aggregateType, aggregateId, data, "1.0", null);
    }

    /** Read a string extension safely. */
    public static Optional<String> readString(CloudEvent event, String extensionName) {
        if (!event.getExtensionNames().contains(extensionName)) {
            return Optional.empty();
        }
        Object value = event.getExtension(extensionName);
        return value != null ? Optional.of(value.toString()) : Optional.empty();
    }

    /** Validate that mandatory extensions are present. */
    public static boolean validateExtensions(CloudEvent event, StringBuilder error) {
        boolean ok = true;
        for (String ext : new String[]{EXT_SOURCE_SERVICE, EXT_TENANT_ID, EXT_TRACE_ID, EXT_CHANNEL, EXT_STORE_CODE, EXT_BIZ_KEY}) {
            if (!event.getExtensionNames().contains(ext)) {
                error.append("Missing extension: ").append(ext).append("; ");
                ok = false;
            }
        }
        return ok;
    }

    /** Convert extension names/values to a plain map (for logging / headers). */
    public static Map<String, String> toMap(CloudEvent event) {
        Map<String, String> map = new java.util.HashMap<>();
        for (String name : event.getExtensionNames()) {
            Object v = event.getExtension(name);
            if (v != null) {
                map.put(name, v.toString());
            }
        }
        return map;
    }
}
