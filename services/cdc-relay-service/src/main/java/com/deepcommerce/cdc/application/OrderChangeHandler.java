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

        try {
            String op = payload.getString("op");
            Struct after = payload.getStruct("after");
            Struct before = payload.getStruct("before");

            switch (op) {
                case "c", "r" -> indexOrder(structToJsonNode(after));
                case "u" -> indexOrder(structToJsonNode(after));
                case "d" -> deleteOrder(structToJsonNode(before));
                default -> log.debug("Unhandled operation: {}", op);
            }
        } catch (Exception e) {
            log.error("Failed to process CDC record: {}", value, e);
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
                node.put(field.name(), ((Number) val).doubleValue());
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

    private void indexOrder(JsonNode orderNode) {
        if (orderNode.isMissingNode() || orderNode.isNull()) {
            return;
        }
        try {
            ObjectNode doc = (ObjectNode) orderNode;
            doc.put("_cdc_timestamp", DateTimeFormatter.ISO_INSTANT.format(Instant.now()));
            doc.put("_cdc_source", "debezium-mysql");

            String orderId = doc.path("id").asText();
            if (orderId == null || orderId.isBlank()) {
                orderId = doc.path("order_no").asText();
            }

            Map<String, Object> docMap = objectMapper.convertValue(doc, Map.class);
            IndexQuery query = new IndexQueryBuilder()
                    .withId(orderId)
                    .withObject(docMap)
                    .build();

            elasticsearchOperations.index(query, IndexCoordinates.of(INDEX_NAME));
            log.info("Indexed order {} to {}", orderId, INDEX_NAME);
        } catch (Exception e) {
            log.error("Failed to index order: {}", orderNode, e);
        }
    }

    private void deleteOrder(JsonNode orderNode) {
        if (orderNode.isMissingNode() || orderNode.isNull()) {
            return;
        }
        try {
            String orderId = orderNode.path("id").asText();
            if (orderId == null || orderId.isBlank()) {
                orderId = orderNode.path("order_no").asText();
            }
            elasticsearchOperations.delete(orderId, IndexCoordinates.of(INDEX_NAME));
            log.info("Deleted order {} from {}", orderId, INDEX_NAME);
        } catch (Exception e) {
            log.error("Failed to delete order from index", e);
        }
    }
}
