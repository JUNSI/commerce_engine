package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata.Job;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata.Jobs;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import static com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata.unavailable;

@Component
class CommerceOrderExportMetadataClient {
    private static final String JOB_PATH = "/internal/commerce/order-export-jobs";
    private static final Duration DEADLINE = Duration.ofSeconds(4);

    private final URI endpoint;
    private final ObjectProvider<CommerceExportServiceCredentials> credentials;
    private final WebClient http = WebClient.builder()
            .clientConnector(new JdkClientHttpConnector(HttpClient.newBuilder().connectTimeout(DEADLINE)
                    .followRedirects(HttpClient.Redirect.NEVER).build()))
            .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(64 * 1024))
            .build();

    CommerceOrderExportMetadataClient(@Value("${ce.order-export.commerce-origin:}") String origin, Environment environment,
            ObjectProvider<CommerceExportServiceCredentials> credentials) {
        this.endpoint = parseOrigin(origin, environment);
        this.credentials = credentials;
    }

    Jobs list(TransactionScope scope, int page, int size) {
        URI uri = buildUri(scope, null, page, size);
        var reply = read(uri, scope, PrivatePage.class, false);
        if (reply.data() == null || reply.data().size() > size || reply.page() == null || reply.page() != page
                || reply.size() == null || reply.size() != size || reply.total() == null || reply.total() < 0) {
            throw unavailable();
        }
        long offset = (long) page * size;
        long expectedRows = Math.min(size, Math.max(0, reply.total() - offset));
        if (reply.data().size() != expectedRows) {
            throw unavailable();
        }
        long pages = reply.total() / size + (reply.total() % size == 0 ? 0 : 1);
        return new Jobs(reply.data().stream().map(CommerceOrderExportMetadataClient::validatedJob).toList(),
                page, size, reply.total(), pages);
    }

    Job detail(TransactionScope scope, long id) {
        Job job = validatedJob(read(buildUri(scope, id, 0, 0), scope, Job.class, true));
        if (job.id() != id) {
            throw unavailable();
        }
        return job;
    }

    private <T> T read(URI uri, TransactionScope scope, Class<T> type, boolean detail) {
        var source = credentials.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        String bearer = source.authorization(scope).filter(CommerceOrderExportMetadataClient::validBearer)
                .orElseThrow(ManagementOrderExportMetadata::unavailable);
        T result;
        try {
            result = http.get().uri(uri).accept(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, bearer)
                    .exchangeToMono(response -> {
                        if (!"v1".equals(response.headers().asHttpHeaders().getFirst("X-CE-Order-Export-Metadata"))) {
                            return Mono.error(unavailable());
                        }
                        return switch (response.statusCode().value()) {
                            case 200 -> response.bodyToMono(type);
                            case 404 -> Mono.error(detail ? new DcException(DcErrorCode.NOT_FOUND) : unavailable());
                            default -> Mono.error(unavailable());
                        };
                    }).block(DEADLINE);
        } catch (DcException expected) {
            throw expected;
        } catch (RuntimeException failure) {
            throw unavailable();
        }
        if (result == null) {
            throw unavailable();
        }
        return result;
    }

    private URI buildUri(TransactionScope scope, Long id, int page, int size) {
        if (endpoint == null) {
            throw unavailable();
        }
        var builder = UriComponentsBuilder.fromUri(endpoint).replacePath(JOB_PATH)
                .queryParam("tenant", "{tenant}").queryParam("maison", "{maison}")
                .queryParam("market", "{market}").queryParam("seller", "{seller}");
        if (id == null) {
            builder.queryParam("page", page).queryParam("size", size);
        } else {
            builder.pathSegment(id.toString());
        }
        return builder.encode().buildAndExpand(scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value()).toUri();
    }

    private static Job validatedJob(Job job) {
        if (job == null || job.id() <= 0 || job.state() == null || job.state().isBlank()
                || (job.rowCount() != null && job.rowCount() < 0)) {
            throw unavailable();
        }
        return job;
    }

    private static boolean validBearer(String authorization) {
        return authorization.length() <= 16_384 && authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                && !authorization.substring(7).isBlank() && authorization.codePoints().noneMatch(Character::isISOControl);
    }

    private static URI parseOrigin(String origin, Environment environment) {
        if (origin.isBlank()) {
            return null;
        }
        try {
            URI uri = IdentityEndpoint.requireTrustedUri(origin, environment);
            return uri.getPath().isEmpty() || "/".equals(uri.getPath()) ? uri : null;
        } catch (IllegalArgumentException failure) {
            return null;
        }
    }

    record PrivatePage(List<Job> data, Integer page, Integer size, Long total) {}
}
