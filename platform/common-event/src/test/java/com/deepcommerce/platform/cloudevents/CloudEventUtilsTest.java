package com.deepcommerce.platform.cloudevents;

import com.deepcommerce.platform.trace.TraceContext;
import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloudEventUtilsTest {

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void shouldBuildCloudEventWithMandatoryExtensions() {
        TraceContext.setTraceId("trace-123");
        TraceContext.setChannel("web");
        TraceContext.setStoreCode("SH001");
        TraceContext.setBizKey("order-456");

        byte[] data = "{\"id\":\"123\"}".getBytes(StandardCharsets.UTF_8);
        CloudEvent event = CloudEventUtils.build(
                "order-service", "order.created", "order", "123", data);

        assertThat(event.getType()).isEqualTo("order.created");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_SOURCE_SERVICE)).hasValue("order-service");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_TRACE_ID)).hasValue("trace-123");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_CHANNEL)).hasValue("web");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_STORE_CODE)).hasValue("SH001");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_BIZ_KEY)).hasValue("order-456");
    }

    @Test
    void shouldRejectOversizedPayload() {
        byte[] huge = new byte[CloudEventUtils.MAX_INLINE_PAYLOAD_BYTES + 1];
        assertThatThrownBy(() ->
                CloudEventUtils.build("svc", "evt", "agg", "id", huge))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Payload exceeds");
    }

    @Test
    void shouldBuildWithDataUrlForLargePayload() {
        TraceContext.setTraceId("trace-789");
        TraceContext.setChannel("app");

        CloudEvent event = CloudEventUtils.buildWithDataUrl(
                "order-service", "order.created", "order", "123",
                "https://oss.example.com/events/123.json", "1.0", null);

        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_DATA_URL))
                .hasValue("https://oss.example.com/events/123.json");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_CHANNEL))
                .hasValue("app");
    }

    @Test
    void shouldValidateMandatoryExtensions() {
        CloudEvent event = CloudEventUtils.build(
                "order-service", "order.created", "order", "123",
                "{}".getBytes(StandardCharsets.UTF_8));

        StringBuilder error = new StringBuilder();
        boolean ok = CloudEventUtils.validateExtensions(event, error);
        // traceid/channel/storecode/bizkey were not set in TraceContext
        assertThat(ok).isFalse();
        assertThat(error.toString()).contains("traceid", "channel", "storecode", "bizkey");
    }
}
