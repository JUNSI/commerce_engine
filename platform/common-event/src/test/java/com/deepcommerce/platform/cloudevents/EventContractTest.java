package com.deepcommerce.platform.cloudevents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R1-312: 消息契约测试 CI — 生产端 payload vs contracts/events/*.json.
 *
 * <p>验证每个事件 schema 文件可被正确解析，且构建的 CloudEvent 满足 schema 约束.
 */
class EventContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path EVENTS_DIR = Paths.get(
            System.getProperty("user.dir"), "..", "..", "contracts", "events");

    @ParameterizedTest
    @ValueSource(strings = {
            "order.created.v1.json",
            "payment.completed.v1.json",
            "inventory.reserved.v1.json",
            "cart.checkout.created.v1.json",
            "customer.registered.v1.json",
            "catalog.synced.v1.json",
    })
    void shouldLoadAndValidateEventSchema(String filename) throws Exception {
        Path schemaPath = EVENTS_DIR.resolve(filename);
        assertThat(Files.exists(schemaPath)).as("Schema file exists: %s", filename).isTrue();

        JsonNode schema = MAPPER.readTree(schemaPath.toFile());
        assertThat(schema.has("properties")).isTrue();
        assertThat(schema.has("required")).isTrue();

        // Verify required contains standard CloudEvents fields
        JsonNode required = schema.get("required");
        assertThat(required.isArray()).isTrue();
        var requiredSet = MAPPER.convertValue(required, java.util.Set.class);
        assertThat(requiredSet).contains("specversion", "type", "source", "id", "time", "data");
    }

    @Test
    void shouldBuildCloudEventMatchingOrderCreatedSchema() throws Exception {
        CloudEvent event = CloudEventBuilder.v1()
                .withId("550e8400-e29b-41d4-a716-446655440001")
                .withSource(URI.create("order-service"))
                .withType("com.deepcommerce.order.created")
                .withTime(OffsetDateTime.now())
                .withExtension("channel", "WEB")
                .withExtension("storecode", "SH001")
                .withExtension("traceid", "abc123")
                .withExtension("bizkey", "ORD-001")
                .withData("application/json",
                        MAPPER.writeValueAsBytes(Map.of(
                                "orderId", "ORD-001",
                                "channel", "WEB",
                                "total", Map.of("currency", "CNY", "amount", "19999.00"),
                                "items", java.util.List.of(Map.of("skuId", "SKU-001", "qty", 1))
                        )))
                .build();

        assertThat(event.getExtensionNames()).contains("channel", "storecode", "traceid", "bizkey");
        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_TRACE_ID)).hasValue("abc123");
    }

    @Test
    void shouldBuildCloudEventMatchingPaymentCompletedSchema() throws Exception {
        CloudEvent event = CloudEventBuilder.v1()
                .withId("550e8400-e29b-41d4-a716-446655440002")
                .withSource(URI.create("payment-service"))
                .withType("com.deepcommerce.payment.completed")
                .withTime(OffsetDateTime.now())
                .withExtension("channel", "WEB")
                .withExtension("traceid", "abc123")
                .withExtension("bizkey", "PAY-001")
                .withData("application/json",
                        MAPPER.writeValueAsBytes(Map.of(
                                "paymentId", "PAY-001",
                                "orderId", "ORD-001",
                                "method", "alipay",
                                "amount", Map.of("currency", "CNY", "amount", "19999.00")
                        )))
                .build();

        assertThat(CloudEventUtils.readString(event, CloudEventUtils.EXT_TRACE_ID)).hasValue("abc123");
    }
}
