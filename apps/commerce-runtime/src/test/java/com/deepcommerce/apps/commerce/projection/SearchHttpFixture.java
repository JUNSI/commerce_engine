package com.deepcommerce.apps.commerce.projection;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Loopback wire fixture for the actual Elasticsearch Java client. No claim of cluster durability. */
final class SearchHttpFixture implements AutoCloseable {
    private final HttpServer server;
    private final ObjectMapper json = new ObjectMapper();
    private final String index = ElasticsearchOrderProjection.INDEX;
    final AtomicInteger requests = new AtomicInteger();
    final AtomicInteger writes = new AtomicInteger();
    volatile boolean offline;
    volatile boolean rewrite;
    volatile boolean async;
    volatile boolean failedShard;
    volatile ObjectNode source;
    private long version = -1;
    private String id;

    SearchHttpFixture() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String endpoint() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    private void handle(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        try (exchange) {
            exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            var path = exchange.getRequestURI().getPath();
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            var body = json.createObjectNode();
            int status = 200;
            if (offline) {
                status = 503;
                body.put("status", status).putObject("error").put("type", "unavailable").put("reason", "fixture");
            } else if (path.endsWith("/_settings")) {
                body.putObject(index).putObject("settings").putObject("index").putObject("translog")
                        .put("durability", async ? "async" : "request");
            } else if (path.endsWith("/_mapping")) {
                var properties = body.putObject(index).putObject("mappings").put("dynamic", "strict").putObject("properties");
                for (var field : List.of("tenantId", "maisonId", "marketId", "sellingLegalEntityId", "orderNo",
                        "channel", "status", "releaseId", "projectionEventId")) properties.putObject(field).put("type", "keyword");
                for (var field : List.of("orderId", "version")) properties.putObject(field).put("type", "long");
            } else if (path.contains("/_doc/") && "PUT".equals(exchange.getRequestMethod())) {
                var incoming = (ObjectNode) json.readTree(exchange.getRequestBody());
                var query = exchange.getRequestURI().getQuery();
                long requested = incoming.get("version").longValue();
                if (!query.contains("version_type=external") || !query.contains("version=" + requested)) {
                    throw new IOException("Expected external version");
                }
                if (requested <= version) {
                    status = 409;
                    body.put("status", status).putObject("error").put("type", "version_conflict_engine_exception")
                            .put("reason", "fixture");
                } else {
                    writes.incrementAndGet();
                    version = requested;
                    id = path.substring(path.lastIndexOf('/') + 1);
                    source = incoming;
                    if (rewrite) source.put("maisonId", "other");
                    body.put("_index", index).put("_id", id).put("_version", version)
                            .put("result", "created").put("_seq_no", 1).put("_primary_term", 1)
                            .putObject("_shards").put("total", 1).put("successful", failedShard ? 0 : 1)
                            .put("failed", failedShard ? 1 : 0);
                }
            } else if (path.endsWith("/_doc/" + id)) {
                body.put("_index", index).put("_id", id).put("_version", version).put("found", true)
                        .set("_source", source);
            } else {
                throw new IOException("Unexpected search route " + path);
            }
            var bytes = json.writeValueAsBytes(body);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @Override public void close() { server.stop(0); }
}
