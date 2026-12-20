package com.deepcommerce.platform;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ConcurrentLinkedQueue;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/** Loopback only. Records wire requests, including unexpected retries. */
public final class AdapterHttpFixture implements AutoCloseable {
    public static final String RESPONSE = "{\"receipt\":\"remote-31\"}";
    private final HttpServer server;
    private final ConcurrentLinkedQueue<Request> requests = new ConcurrentLinkedQueue<>();
    private volatile int status = 200;

    private record Request(String method, String path, String query, String body, String trace, String budget) {}

    public AdapterHttpFixture() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var uri = exchange.getRequestURI();
                var headers = exchange.getRequestHeaders();
                requests.add(new Request(exchange.getRequestMethod(), uri.getPath(), uri.getQuery(),
                        new String(exchange.getRequestBody().readAllBytes(), UTF_8),
                        headers.getFirst("traceparent"), headers.getFirst("X-Budget-Remaining")));
                int code = status;
                byte[] result = (code == 200 ? RESPONSE : "{\"error\":\"unavailable\"}").getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(code, result.length);
                exchange.getResponseBody().write(result);
            }
        });
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void unavailable() {
        status = 503;
    }

    public void verify(String method, String path, String... fragments) {
        var request = requests.poll();
        assertThat(request).isNotNull();
        assertThat(request.method()).isEqualTo(method);
        assertThat(request.path()).isEqualTo(path);
        assertThat(request.trace()).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        assertThat(request.budget()).isNotBlank();
        if (fragments.length > 0) {
            assertThat(method.equals("GET") ? request.query() : request.body()).contains(fragments);
        }
        assertThat(requests).isEmpty();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
