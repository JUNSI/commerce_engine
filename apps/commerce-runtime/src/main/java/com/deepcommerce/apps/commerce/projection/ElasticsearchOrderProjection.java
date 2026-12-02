package com.deepcommerce.apps.commerce.projection;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Result;
import co.elastic.clients.elasticsearch._types.VersionType;
import co.elastic.clients.elasticsearch._types.mapping.DynamicMapping;
import co.elastic.clients.elasticsearch._types.mapping.TypeMapping;
import co.elastic.clients.elasticsearch.core.IndexRequest;
import co.elastic.clients.elasticsearch.indices.CreateIndexRequest;
import co.elastic.clients.elasticsearch.indices.IndexSettings;
import co.elastic.clients.elasticsearch.indices.TranslogDurability;
import co.elastic.clients.json.JsonData;
import com.deepcommerce.platform.consumer.InboxReconciliationRequiredException;
import com.deepcommerce.platform.consumer.RetryableInboxException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.cloudevents.CloudEvent;
import org.elasticsearch.client.ResponseException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/** Private CE materialization: a real Elasticsearch receipt is the external durable/idempotency barrier.
 * No local Inbox APPLIED record stands in for a remote write. Calls happen outside local DB transactions. */
public final class ElasticsearchOrderProjection {
    public static final String INDEX = "commerce-order-search-v1";
    public enum Outcome { WRITTEN, DUPLICATE, SUPERSEDED }
    private final ElasticsearchClient client;
    private final OrderSearchProjectionReader origins;
    private final ObjectMapper mapper;

    public ElasticsearchOrderProjection(ElasticsearchClient client, OrderSearchProjectionReader origins, ObjectMapper mapper) {
        this.client = client;
        this.origins = origins;
        // JSON carries numbers, not Jackson's IntNode/LongNode distinction. IDs and versions are longs.
        this.mapper = mapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                DeserializationFeature.USE_LONG_FOR_INTS);
    }

    public Outcome project(CloudEvent event) {
        requireNoDatabaseTransaction();
        var snapshot = origins.read(event); // This short, read-only local transaction ends before any external call.
        requireNoDatabaseTransaction();
        String id = documentId(snapshot.tenantId(), snapshot.orderId());
        var expected = document(snapshot, event.getId());
        try {
            ensureIndex();
            try {
                var response = client.index(new IndexRequest.Builder<JsonData>().index(INDEX).id(id)
                        .version(snapshot.version()).versionType(VersionType.External)
                        .document(JsonData.fromJson(expected.toString())).build());
                if (!INDEX.equals(response.index()) || !id.equals(response.id()) || response.version() != snapshot.version()
                        || response.shards().successful().longValue() < 1 || response.shards().failed().longValue() != 0
                        || (response.result() != Result.Created && response.result() != Result.Updated)) {
                    throw new InboxReconciliationRequiredException("Unverifiable search write receipt");
                }
                // Verify actual stored source too: an existing ingest pipeline must not silently rewrite origin facts.
                var verified = verifyExisting(id, snapshot, event.getId(), expected);
                return verified == Outcome.DUPLICATE ? Outcome.WRITTEN : verified;
            } catch (ElasticsearchException | ResponseException conflict) {
                if (status(conflict) != 409) throw conflict;
                return verifyExisting(id, snapshot, event.getId(), expected);
            }
        } catch (ElasticsearchException | ResponseException unavailable) {
            if (status(unavailable) == 429 || status(unavailable) >= 500) {
                throw new RetryableInboxException("Order search temporarily rejected the projection", unavailable);
            }
            throw new InboxReconciliationRequiredException("Order search requires configuration or data reconciliation");
        } catch (IOException unavailable) {
            throw new RetryableInboxException("Order search connection is unavailable", unavailable);
        }
    }

    private Outcome verifyExisting(String id, OrderSearchProjection requested, String eventId, JsonNode expected) throws IOException {
        var current = client.get(get -> get.index(INDEX).id(id), JsonData.class);
        if (!current.found() || current.version() == null || current.source() == null) {
            throw new RetryableInboxException("Search conflict has no durable document; retry original delivery");
        }
        var actual = mapper.readTree(current.source().toJson().toString());
        var originId = actual.get("projectionEventId");
        if (originId == null || !originId.isTextual()) throw new InboxReconciliationRequiredException("Search document has no proven local origin");
        OrderSearchProjection pinned;
        try { pinned = origins.readStored(originId.asText()); }
        catch (com.deepcommerce.platform.consumer.InvalidInboxEventException unproven) {
            throw new InboxReconciliationRequiredException("Search document has an unproven local origin");
        }
        requireNoDatabaseTransaction();
        if (!id.equals(documentId(pinned.tenantId(), pinned.orderId())) || current.version() != pinned.version()
                || !actual.equals(document(pinned, originId.asText()))) {
            throw new InboxReconciliationRequiredException("Search document differs from its immutable local origin");
        }
        if (current.version() > requested.version()) return Outcome.SUPERSEDED;
        if (current.version() == requested.version() && eventId.equals(originId.asText()) && expected.equals(actual)) {
            return Outcome.DUPLICATE;
        }
        throw new InboxReconciliationRequiredException("Search version conflicts with a different local event");
    }

    private ObjectNode document(OrderSearchProjection snapshot, String eventId) {
        ObjectNode document = mapper.valueToTree(snapshot);
        document.put("projectionEventId", eventId);
        return document;
    }

    public static String documentId(String tenant, long orderId) {
        new com.deepcommerce.platform.ownership.TransactionScope.TenantId(tenant);
        if (orderId <= 0) throw new IllegalArgumentException("Persisted numeric order ID required");
        return Base64.getUrlEncoder().withoutPadding().encodeToString(tenant.getBytes(StandardCharsets.UTF_8)) + ":" + orderId;
    }

    private void ensureIndex() throws IOException {
        if (!client.indices().exists(request -> request.index(INDEX)).value()) {
            try {
                client.indices().create(new CreateIndexRequest.Builder().index(INDEX)
                        .withJson(new StringReader(INDEX_DEFINITION))
                        .settings(settings -> settings.translog(translog -> translog.durability(TranslogDurability.Request)))
                        .build());
            } catch (ElasticsearchException | ResponseException race) {
                if (status(race) != 400 || !client.indices().exists(request -> request.index(INDEX)).value()) throw race;
            }
        }
        var state = client.indices().getSettings(request -> request.index(INDEX).includeDefaults(true)).get(INDEX);
        var configured = state == null ? null : translogDurability(state.settings());
        var effective = configured == null && state != null ? translogDurability(state.defaults()) : configured;
        if (effective != TranslogDurability.Request) {
            throw new InboxReconciliationRequiredException("Private order index requires request translog durability");
        }
        TypeMapping mapping = client.indices().getMapping(request -> request.index(INDEX)).get(INDEX).mappings();
        if (mapping.dynamic() != DynamicMapping.Strict) throw incompatible();
        for (String field : List.of("tenantId","maisonId","marketId","sellingLegalEntityId","orderNo","externalOrderNumber",
                "channel","status","customerExternalId","currency","riskDecision","ecomManagerDecision","projectionEventId")) {
            var property = mapping.properties().get(field);
            if (property == null || !property.isKeyword() || property.keyword().normalizer() != null
                    || Boolean.FALSE.equals(property.keyword().index())) throw incompatible();
        }
        for (String field : List.of("orderId","version","customerId")) {
            if (mapping.properties().get(field) == null || !mapping.properties().get(field).isLong()) throw incompatible();
        }
        var amount = mapping.properties().get("totalAmount");
        if (amount == null || !amount.isScaledFloat() || !Double.valueOf(100).equals(amount.scaledFloat().scalingFactor())
                || mapping.properties().get("createdAt") == null || !mapping.properties().get("createdAt").isDate()) throw incompatible();
    }

    private static TranslogDurability translogDurability(IndexSettings settings) {
        if (settings == null) {
            return null;
        }
        var index = settings.index() == null ? settings : settings.index();
        return index.translog() == null ? null : index.translog().durability();
    }

    private static InboxReconciliationRequiredException incompatible() {
        return new InboxReconciliationRequiredException("Private order index mapping is incompatible; no index replacement attempted");
    }
    private static int status(Exception failure) {
        // The pinned low-level transport can propagate ResponseException before decoding a typed error.
        return failure instanceof ResponseException response ? response.getResponse().getStatusLine().getStatusCode()
                : ((ElasticsearchException) failure).status();
    }
    private static void requireNoDatabaseTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("External order search must run outside database transactions");
        }
    }
    private static final String INDEX_DEFINITION = """
        {"mappings":{"dynamic":"strict","properties":{
          "orderId":{"type":"long"},"version":{"type":"long"},
          "tenantId":{"type":"keyword"},"maisonId":{"type":"keyword"},"marketId":{"type":"keyword"},
          "sellingLegalEntityId":{"type":"keyword"},"orderNo":{"type":"keyword"},"externalOrderNumber":{"type":"keyword"},
          "channel":{"type":"keyword"},"status":{"type":"keyword"},"customerId":{"type":"long"},
          "customerExternalId":{"type":"keyword"},"totalAmount":{"type":"scaled_float","scaling_factor":100},
          "currency":{"type":"keyword"},"riskDecision":{"type":"keyword"},"ecomManagerDecision":{"type":"keyword"},
          "createdAt":{"type":"date","format":"strict_date_optional_time_nanos||epoch_millis"},
          "projectionEventId":{"type":"keyword"}}}}
        """;
}
