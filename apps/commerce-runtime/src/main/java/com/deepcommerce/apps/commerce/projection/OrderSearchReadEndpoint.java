package com.deepcommerce.apps.commerce.projection;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.JsonData;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

/** Exact-number lookup. A stale, unavailable or unverifiable projection cannot be presented as a missing order. */
@RestController
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.read.enabled", havingValue = "true")
class OrderSearchReadEndpoint {
    record Match(String orderNo, String status, String channel, long version) {}

    private final ObjectProvider<OrderSearchAccess> access;
    private final OrderSearchProjectionOrigin origins;
    private final ElasticsearchClient client;
    private final ObjectMapper mapper;

    OrderSearchReadEndpoint(ObjectProvider<OrderSearchAccess> access, OrderSearchProjectionOrigin origins,
                            RestClientTransport transport, ObjectMapper mapper) {
        this.access = access;
        this.origins = origins;
        this.client = new ElasticsearchClient(transport);
        this.mapper = mapper.copy().enable(DeserializationFeature.USE_LONG_FOR_INTS);
    }

    @PostMapping(consumes = "application/json", value = "/api/v1/orders/search")
    ResponseEntity<Match> search(@RequestBody byte[] body, HttpServletRequest request) {
        var bearer = OrderSearchRequest.bearer(request);
        if (bearer == null) return error(401);
        OrderSearchRequest lookup;
        try {
            lookup = OrderSearchRequest.parse(body, true);
        } catch (IOException | IllegalArgumentException invalid) {
            return error(400);
        }
        var scope = lookup.scope();
        try {
            var candidates = access.stream().limit(2).toList();
            if (candidates.size() != 1 || TransactionSynchronizationManager.isActualTransactionActive()) return error(503);
            var authority = candidates.get(0);
            var revision = authority.authorize(bearer, lookup.kind(), scope, lookup.orderNo()).current();
            var id = ElasticsearchOrderProjection.documentId(scope.getTenantId(), revision.orderId());
            var index = ElasticsearchOrderProjection.INDEX;
            var hit = client.get(get -> get.index(index).id(id), JsonData.class);
            if (!hit.found() || !index.equals(hit.index()) || !id.equals(hit.id()) || hit.source() == null
                    || hit.version() == null || hit.version() != revision.version()) return error(503);
            var source = mapper.readTree(hit.source().toJson().toString());
            var event = source.path("projectionEventId");
            if (!event.isTextual()) return error(503);
            var pinned = origins.load(event.textValue()).snapshot();
            ObjectNode expected = mapper.valueToTree(pinned);
            expected.put("projectionEventId", event.textValue());
            if (!expected.equals(source) || pinned.orderId() != revision.orderId()
                    || pinned.version() != revision.version() || !pinned.tenantId().equals(scope.getTenantId())
                    || !pinned.maisonId().equals(scope.getMaisonId()) || !pinned.marketId().equals(scope.getMarketId())
                    || !pinned.sellingLegalEntityId().equals(scope.getSellingEntityId())
                    || !pinned.orderNo().equals(lookup.orderNo()) || !pinned.status().equals(revision.status())
                    || !pinned.channel().equals(revision.channel())) return error(503);
            // The original selection may cache a principal whose access was revoked during I/O.
            var current = authority.authorize(bearer, lookup.kind(), scope, lookup.orderNo()).current();
            if (!revision.equals(current)) return error(503);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(new Match(pinned.orderNo(), pinned.status(), pinned.channel(), pinned.version()));
        } catch (DcException denied) {
            return error(switch (denied.getErrorCode()) {
                case UNAUTHORIZED -> 401;
                case FORBIDDEN -> 403;
                case NOT_FOUND -> 404;
                case INVALID_REQUEST -> 400;
                default -> 503;
            });
        } catch (IOException | RuntimeException unavailable) {
            return error(503);
        }
    }

    private static ResponseEntity<Match> error(int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }
}
