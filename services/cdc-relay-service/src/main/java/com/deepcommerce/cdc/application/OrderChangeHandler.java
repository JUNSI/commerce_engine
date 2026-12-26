package com.deepcommerce.cdc.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.connect.data.Field;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.source.SourceRecord;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderChangeHandler {

    private final ElasticsearchOperations elasticsearchOperations;
    private final ObjectMapper objectMapper;

    private static final String INDEX_NAME = "order_list_view";

    public void handle(SourceRecord record) {
        String topic = record.topic();
        if (topic == null) {
            return;
        }

        Object value = record.value();
        if (!(value instanceof Struct payload)) {
            return;
        }

        // Filter for order table events
        Object source = payload.get("source");
        if (source instanceof Struct sourceStruct) {
            String table = sourceStruct.getString("table");
            if (table == null || !table.equals("orders")) {
                return;
            }
        } else {
            return;
        }

        // Propagate failures to the connector. A failed write must not look like a consumed change.
        switch (payload.getString("op")) {
            case "c", "r", "u" -> indexOrder(structToJsonNode(payload.getStruct("after")));
            case "d" -> deleteOrder(structToJsonNode(payload.getStruct("before")));
            default -> log.debug("Ignoring non-row change");
        }
    }

    private JsonNode structToJsonNode(Struct struct) {
        if (struct == null) {
            return objectMapper.nullNode();
        }
        ObjectNode node = objectMapper.createObjectNode();
        for (Field field : struct.schema().fields()) {
            Object val = struct.get(field);
            if (val == null) {
                node.putNull(field.name());
            } else if (val instanceof String) {
                node.put(field.name(), (String) val);
            } else if (val instanceof Number) {
                node.set(field.name(), objectMapper.valueToTree(val));
            } else if (val instanceof Boolean) {
                node.put(field.name(), (Boolean) val);
            } else if (val instanceof Struct) {
                node.set(field.name(), structToJsonNode((Struct) val));
            } else {
                node.put(field.name(), val.toString());
            }
        }
        return node;
    }

    private String documentId(JsonNode row) {
        JsonNode id = row.path("id");
        if (id.isIntegralNumber() || (id.isTextual() && !id.textValue().isBlank())) {
            return id.asText();
        }
        String number = row.path("order_no").textValue();
        if (number == null || number.isBlank()) {
            throw new IllegalArgumentException("Missing order document identity");
        }
        return number;
    }

    private void indexOrder(JsonNode orderNode) {
        String orderId = documentId(orderNode);
        ObjectNode doc = (ObjectNode) orderNode;
        doc.put("_cdc_timestamp", DateTimeFormatter.ISO_INSTANT.format(Instant.now()));
        doc.put("_cdc_source", "debezium-mysql");

        Map<String, Object> docMap = objectMapper.convertValue(doc, Map.class);
        IndexQuery query = new IndexQueryBuilder()
                .withId(orderId)
                .withObject(docMap)
                .build();
        elasticsearchOperations.index(query, IndexCoordinates.of(INDEX_NAME));
    }

    private void deleteOrder(JsonNode orderNode) {
        elasticsearchOperations.delete(documentId(orderNode), IndexCoordinates.of(INDEX_NAME));
    }
}
