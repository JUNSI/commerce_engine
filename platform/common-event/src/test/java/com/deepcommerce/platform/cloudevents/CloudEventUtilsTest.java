package com.deepcommerce.platform.cloudevents;

import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CloudEventUtilsTest {

    @Test
    void explicitTenantExtensionOverridesThreadContext() {
        CloudEvent event = CloudEventUtils.build(
            "payment-runtime", "payment.paid.v1", "payment", "PAY-1",
            "{}".getBytes(StandardCharsets.UTF_8), "1.0", null, "evt-1",
            "maison-a", "trace-1", "corr-1", "web", "STORE-1", "biz-1");
        assertEquals("maison-a", event.getExtension("tenantid"));
        assertEquals("trace-1", event.getExtension("traceid"));
        assertEquals("evt-1", event.getId());
    }
}
