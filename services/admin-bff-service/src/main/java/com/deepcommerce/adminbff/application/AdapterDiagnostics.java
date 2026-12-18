package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.http.BoundedResponseBody;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Optional;

/** Only Integration can resolve an approved diagnostic plan to a transport, destination and synthetic payload. */
@Service
public final class AdapterDiagnostics {
    public enum Family { ADAPTER, CRM }
    public record Grant(String subject, String tenant, String maison, String market, String seller,
                        String channel, Family family, String vendor, String planId) {
        TransactionScope scope() {
            return TransactionScope.builder().tenantId(tenant).maisonId(maison).marketId(market)
                    .sellingEntityId(seller).build();
        }

        void validate() {
            scope();
            for (var part : List.of(subject, tenant, maison, market, seller, channel, vendor, planId)) {
                if (!ScopeIdentifier.isExact(part)) throw new IllegalArgumentException("Invalid grant");
            }
            if (family == null || !planId.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("Invalid plan");
        }
    }
    public record Settings(String endpoint, String sslBundle, List<Grant> grants) {}

    private final Optional<ScopedCallMetrics> metrics;
    private final ObjectMapper mapper;
    private final List<Grant> grants;
    private final HttpClient client;
    private final URI endpoint;

    public AdapterDiagnostics(Environment environment, ObjectProvider<SslBundles> bundles, ObjectMapper mapper,
                              Optional<ScopedCallMetrics> metrics) {
        this.metrics = metrics;
        this.mapper = mapper;
        if (!environment.getProperty("ce.adapter-diagnostics.enabled", Boolean.class, false)) {
            grants = List.of();
            client = null;
            endpoint = null;
            return;
        }
        var settings = Binder.get(environment).bind("ce.adapter-diagnostics", Settings.class).get();
        endpoint = IdentityEndpoint.requireTrustedUri(settings.endpoint(), environment);
        if (!"/internal/v1/diagnostics/run".equals(endpoint.getRawPath())) {
            throw new IllegalArgumentException("Expected a fixed Integration diagnostics endpoint");
        }
        grants = List.copyOf(settings.grants());
        grants.forEach(Grant::validate);
        if (grants.isEmpty() || Set.copyOf(grants).size() != grants.size()) {
            throw new IllegalArgumentException("Explicit unique diagnostic grants required");
        }
        var builder = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(2));
        if ("https".equals(endpoint.getScheme())) {
            var bundle = bundles.getObject().getBundle(settings.sslBundle());
            if (bundle.getStores().getKeyStore() == null || bundle.getStores().getTrustStore() == null) {
                throw new IllegalArgumentException("Integration requires client keys and a trust store");
            }
            builder.sslContext(bundle.createSslContext());
        }
        client = builder.build();
    }

    public Map<String, Object> run(Family family, String vendor, Map<String, Object> body) {
        var user = UserContext.get();
        if (user == null || user.getUserId() == null || user.getUserId().isBlank()) throw error(HttpStatus.UNAUTHORIZED);
        var scope = user.getActiveTransactionScope();
        if (scope == null || !user.hasPermission("ic:adp:edit") || user.getChannelScope() == null
                || user.getChannelScope().isEmpty()) throw error(HttpStatus.FORBIDDEN);
        if (body == null || body.size() != 1 || !(body.get("planId") instanceof String plan)
                || !plan.matches("[A-Za-z0-9_-]{1,64}")) throw error(HttpStatus.BAD_REQUEST);
        if (client == null) throw error(HttpStatus.SERVICE_UNAVAILABLE);
        var matches = grants.stream().filter(g -> g.family() == family && g.vendor().equals(vendor)
                && g.subject().equals(user.getUserId()) && g.scope().equals(scope) && g.planId().equals(plan)
                && user.getChannelScope().contains(g.channel())).toList();
        if (matches.size() != 1) throw error(HttpStatus.FORBIDDEN);
        var attempt = UUID.randomUUID();
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(
                            Map.of("attemptId", attempt, "grant", matches.get(0))))).build();
            long start = System.nanoTime();
            var response = client.send(request, ignored -> new BoundedResponseBody(4096));
            if (response.statusCode() != 200) throw error(HttpStatus.BAD_GATEWAY);
            JsonNode receipt = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(response.body());
            if (receipt == null || !receipt.isObject() || !attempt.toString().equals(receipt.path("attemptId").textValue())
                    || !plan.equals(receipt.path("planId").textValue())
                    || !receipt.path("statusCode").isInt()) throw error(HttpStatus.BAD_GATEWAY);
            int status = receipt.path("statusCode").intValue();
            if (status < 200 || status > 599) throw error(HttpStatus.BAD_GATEWAY);
            long duration = Duration.ofNanos(System.nanoTime() - start).toMillis();
            metrics.ifPresent(store -> store.record(matches.get(0), attempt, status, duration));
            return Map.of("success", status < 300, "statusCode", status, "durationMs", duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw error(HttpStatus.SERVICE_UNAVAILABLE);
        } catch (IOException unavailable) {
            throw error(HttpStatus.BAD_GATEWAY);
        }
    }

    private static ResponseStatusException error(HttpStatus status) {
        return new ResponseStatusException(status);
    }
}
