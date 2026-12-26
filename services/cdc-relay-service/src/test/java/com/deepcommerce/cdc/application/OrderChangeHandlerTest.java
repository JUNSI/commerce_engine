package com.deepcommerce.cdc.application;

import java.time.Instant;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.data.SchemaBuilder;
import org.apache.kafka.connect.data.Struct;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderChangeHandlerTest {
    private static final String TOPIC = "order-db-server.order_db.orders";
    private static final IndexCoordinates INDEX = IndexCoordinates.of("order_list_view");
    private static final long ID = 9007199254740993L;
    private static final Schema SOURCE = SchemaBuilder.struct().optional()
            .field("table", Schema.OPTIONAL_STRING_SCHEMA).build();
    private static final Schema ROW = SchemaBuilder.struct().optional().field("id", Schema.OPTIONAL_INT64_SCHEMA)
            .field("order_no", Schema.OPTIONAL_STRING_SCHEMA).field("amount", Schema.STRING_SCHEMA)
            .field("paid", Schema.BOOLEAN_SCHEMA).build();
    private static final Schema ENVELOPE = SchemaBuilder.struct().field("source", SOURCE)
            .field("op", Schema.STRING_SCHEMA).field("before", ROW).field("after", ROW).build();

    private final ElasticsearchOperations search = mock(ElasticsearchOperations.class);
    private final OrderChangeHandler handler = new OrderChangeHandler(search, new ObjectMapper());

    private Struct row(Long id, String number) {
        return new Struct(ROW).put("id", id).put("order_no", number).put("amount", "19999.00").put("paid", true);
    }

    private SourceRecord event(String table, String op, Struct before, Struct after) {
        var source = table == null ? null : new Struct(SOURCE).put("table", table);
        var value = new Struct(ENVELOPE).put("source", source).put("op", op)
                .put("before", before).put("after", after);
        return new SourceRecord(Map.of(), Map.of(), TOPIC, ENVELOPE, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"c", "r", "u"})
    void indexesAfterImageWithExactBigintAndMetadata(String op) {
        handler.handle(event("orders", op, row(7L, "old"), row(ID, "new")));
        var query = ArgumentCaptor.forClass(IndexQuery.class);
        verify(search).index(query.capture(), eq(INDEX));
        assertThat(query.getValue().getId()).isEqualTo(Long.toString(ID));
        Map<?, ?> doc = (Map<?, ?>) query.getValue().getObject();
        assertThat(doc.get("id")).isEqualTo(ID);
        assertThat(doc.get("order_no")).isEqualTo("new");
        assertThat(doc.get("amount")).isEqualTo("19999.00");
        assertThat(doc.get("paid")).isEqualTo(true);
        assertThat(doc.get("_cdc_source")).isEqualTo("debezium-mysql");
        assertThat(Instant.parse((String) doc.get("_cdc_timestamp"))).isNotNull();
        verifyNoMoreInteractions(search);
    }

    @Test
    void deletesUsingBeforeImageAndFallsBackToOrderNumberForNullId() {
        handler.handle(event("orders", "d", row(ID, "n"), null));
        verify(search).delete(Long.toString(ID), INDEX);
        handler.handle(event("orders", "c", null, row(null, "A-01")));
        verify(search).index(argThat(q -> "A-01".equals(q.getId())), eq(INDEX));
        handler.handle(event("orders", "d", row(null, "A-01"), null));
        verify(search).delete("A-01", INDEX);
        verifyNoMoreInteractions(search);
    }

    @Test
    void ignoresTombstonesOtherTablesAndUnrelatedOperations() {
        handler.handle(new SourceRecord(Map.of(), Map.of(), TOPIC, null, null));
        handler.handle(event(null, "c", null, row(ID, "A")));
        handler.handle(event("payments", "d", row(ID, "A"), null));
        handler.handle(event("orders", "t", null, null));
        verifyNoInteractions(search);
    }

    @Test
    void refusesMissingIdentityInsteadOfWritingAnAnonymousDocument() {
        assertThatThrownBy(() -> handler.handle(event("orders", "u", null, row(null, " "))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> handler.handle(event("orders", "d", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(search);
    }

    @Test
    void searchFailuresReachTheDebeziumCallbackForBothOperations() {
        var failure = new IllegalStateException("search unavailable");
        when(search.index(any(IndexQuery.class), eq(INDEX))).thenThrow(failure);
        when(search.delete(anyString(), eq(INDEX))).thenThrow(failure);
        assertThatThrownBy(() -> handler.handle(event("orders", "c", null, row(ID, "A")))).isSameAs(failure);
        assertThatThrownBy(() -> handler.handle(event("orders", "d", row(ID, "A"), null))).isSameAs(failure);
    }
}
