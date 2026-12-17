package com.deepcommerce.apps.commerce.projection;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Disposable, loopback-only node. Never connects to a configured application cluster. */
final class LocalSearchNode implements AutoCloseable {
    private final Path root;
    private final int port;
    private Process process;

    LocalSearchNode(Path root) throws IOException {
        this.root = root;
        try (var socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            port = socket.getLocalPort();
        }
    }

    String endpoint() {
        return "http://127.0.0.1:" + port;
    }

    void start() throws Exception {
        var binary = Path.of(System.getenv("CE_TEST_ES_HOME"), "bin", "elasticsearch");
        var builder = new ProcessBuilder(binary.toString(), "-Ediscovery.type=single-node",
                "-Enetwork.host=127.0.0.1", "-Ehttp.port=" + port, "-Etransport.port=0",
                "-Ecluster.name=ce-recovery-" + port, "-Epath.data=" + root.resolve("data"),
                "-Epath.logs=" + root.resolve("logs"), "-Expack.security.enabled=false",
                "-Eingest.geoip.downloader.enabled=false", "-Expack.ml.enabled=false");
        builder.environment().remove("ES_PATH_CONF");
        builder.environment().remove("ES_JAVA_HOME");
        builder.environment().put("ES_JAVA_OPTS", "-Xms512m -Xmx512m");
        process = builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(
                root.resolve("node.log").toFile())).start();
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
        var health = HttpRequest.newBuilder(URI.create(endpoint()
                + "/_cluster/health?wait_for_status=yellow&timeout=1s")).timeout(Duration.ofSeconds(3)).build();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (process.isAlive() && System.nanoTime() < deadline) {
            try {
                if (http.send(health, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) return;
            } catch (IOException starting) {
                // Node is still starting or recovering shards.
            }
            Thread.sleep(300);
        }
        throw new IllegalStateException("Local Elasticsearch failed to start, see " + root.resolve("node.log"));
    }

    @Override public void close() throws InterruptedException {
        if (process == null || !process.isAlive()) return;
        process.destroy();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
            throw new IllegalStateException("Elasticsearch did not stop cleanly");
        }
    }
}
