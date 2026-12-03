package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata.Job;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata.Jobs;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static com.deepcommerce.apps.management.reporting.ManagementOrderExportAccess.unavailable;

@Component
class CommerceOrderExportClient {
    private static final String JOB_PATH = "/internal/commerce/order-export-jobs";
    private static final Duration DEADLINE = Duration.ofSeconds(4);
    private static final MediaType CSV = new MediaType("text", "csv");

    private final URI endpoint;
    private final ObjectProvider<CommerceExportServiceCredentials> credentials;
    private final ObjectProvider<CommerceExportDownloadCredentials> downloadCredentials;
    private final Duration downloadIdleTimeout;
    private final WebClient http = WebClient.builder()
            .clientConnector(new JdkClientHttpConnector(HttpClient.newBuilder().connectTimeout(DEADLINE)
                    .followRedirects(HttpClient.Redirect.NEVER).build()))
            .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(64 * 1024))
            .build();

    CommerceOrderExportClient(@Value("${ce.order-export.commerce-origin:}") String origin, Environment environment,
            ObjectProvider<CommerceExportServiceCredentials> credentials,
            ObjectProvider<CommerceExportDownloadCredentials> downloadCredentials,
            @Value("${ce.order-export.download-idle-timeout:30s}") String downloadIdleTimeout) {
        this.endpoint = parseOrigin(origin, environment);
        this.credentials = credentials;
        this.downloadCredentials = downloadCredentials;
        this.downloadIdleTimeout = parseIdleTimeout(downloadIdleTimeout);
    }

    Jobs list(TransactionScope scope, int page, int size) {
        return list(scope, page, size, null);
    }

    Jobs list(TransactionScope scope, int page, int size, String sort) {
        var request = scopedUri(scope).queryParam("page", page).queryParam("size", size);
        if (sort != null) {
            request.queryParam("sort", sort);
        }
        URI uri = request.build(true).toUri();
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
        return new Jobs(reply.data().stream().map(CommerceOrderExportClient::validatedJob).toList(),
                page, size, reply.total(), pages);
    }

    Job detail(TransactionScope scope, long id) {
        Job job = validatedJob(read(scopedUri(scope).pathSegment(Long.toString(id)).build(true).toUri(), scope, Job.class, true));
        if (job.id() != id) {
            throw unavailable();
        }
        return job;
    }

    Job detailByNumber(TransactionScope scope, String jobNumber) {
        URI uri = scopedUri(scope).pathSegment("by-job-number", jobNumber).build(true).toUri();
        Job job = validatedJob(read(uri, scope, Job.class, true));
        if (!jobNumber.equals(job.jobNumber())) {
            throw unavailable();
        }
        return job;
    }

    String submit(TransactionScope scope, String operator, String bearer, String key, JsonNode request) {
        if (!validBearer(bearer)) {
            throw unavailable();
        }
        URI uri = scopedUri(scope).pathSegment("submit").build(true).toUri();
        try {
            var receipt = http.post().uri(uri).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key)
                    .bodyValue(new Submission(operator, request))
                    .exchangeToMono(response -> {
                        if (!"v1".equals(response.headers().asHttpHeaders().getFirst("X-CE-Order-Export-Submit"))) {
                            return Mono.error(unavailable());
                        }
                        return switch (response.statusCode().value()) {
                            case 200 -> response.bodyToMono(SubmissionReceipt.class);
                            case 400 -> Mono.error(new DcException(DcErrorCode.INVALID_REQUEST));
                            case 409 -> Mono.error(new DcException(DcErrorCode.CONFLICT));
                            case 422 -> Mono.error(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY));
                            default -> Mono.error(unavailable());
                        };
                    }).block(DEADLINE);
            if (receipt == null) {
                throw unavailable();
            }
            return OrderExportTaskReference.of(receipt.jobNumber());
        } catch (DcException | ResponseStatusException expected) {
            throw expected;
        } catch (RuntimeException failure) {
            throw unavailable();
        }
    }

    private record Submission(String operator, JsonNode request) {}
    private record SubmissionReceipt(String jobNumber) {}

    private <T> T read(URI uri, TransactionScope scope, Class<T> type, boolean detail) {
        var source = credentials.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        String bearer = source.authorization(scope).filter(CommerceOrderExportClient::validBearer)
                .orElseThrow(ManagementOrderExportAccess::unavailable);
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

    void download(TransactionScope scope, long id, ManagementOrderExportDownload.Destination destination) throws IOException {
        download(scope, scopedUri(scope).pathSegment(Long.toString(id), "download").build(true).toUri(), destination);
    }

    void downloadByNumber(TransactionScope scope, String jobNumber, ManagementOrderExportDownload.Destination destination) throws IOException {
        download(scope, numberedDownloadUri(scope, jobNumber), destination);
    }

    long downloadSizeByNumber(TransactionScope scope, String jobNumber) {
        if (downloadIdleTimeout == null) {
            throw unavailable();
        }
        URI uri = numberedDownloadUri(scope, jobNumber);
        String bearer = downloadBearer(scope);
        try {
            Long size = http.head().uri(uri).accept(CSV).header(HttpHeaders.AUTHORIZATION, bearer)
                    .exchangeToMono(response -> Mono.fromCallable(() -> downloadSize(response)))
                    .block(downloadIdleTimeout);
            if (size == null) {
                throw unavailable();
            }
            return size;
        } catch (DcException expected) {
            throw expected;
        } catch (RuntimeException failure) {
            throw unavailable();
        }
    }

    private URI numberedDownloadUri(TransactionScope scope, String jobNumber) {
        return scopedUri(scope).pathSegment("by-job-number", jobNumber, "download").build(true).toUri();
    }

    private String downloadBearer(TransactionScope scope) {
        var source = downloadCredentials.getIfUnique();
        if (source == null) {
            throw unavailable();
        }
        return source.authorization(scope).filter(CommerceOrderExportClient::validBearer)
                .orElseThrow(ManagementOrderExportAccess::unavailable);
    }

    private void download(TransactionScope scope, URI uri, ManagementOrderExportDownload.Destination destination) throws IOException {
        if (downloadIdleTimeout == null) {
            throw unavailable();
        }
        String bearer = downloadBearer(scope);
        boolean started = false;
        try (var response = http.get().uri(uri).accept(CSV).header(HttpHeaders.AUTHORIZATION, bearer)
                .exchangeToFlux(CommerceOrderExportClient::downloadFrames)
                .timeout(downloadIdleTimeout).toStream(1)) {
            var frames = response.iterator();
            if (!frames.hasNext() || !(frames.next() instanceof DownloadStart first)) {
                throw unavailable();
            }
            long remaining = first.bytes();
            OutputStream output = null;
            byte[] last = null;
            while (frames.hasNext()) {
                var chunk = ((DownloadChunk) frames.next()).bytes();
                if (chunk.length > remaining) {
                    throw badLength(started);
                }
                if (chunk.length == 0) {
                    continue;
                }
                remaining -= chunk.length;
                if (remaining == 0) {
                    last = chunk;
                } else {
                    if (output == null) {
                        output = destination.open(first.bytes());
                        started = true;
                    }
                    output.write(chunk);
                }
            }
            if (remaining != 0) {
                throw badLength(started);
            }
            if (!started) {
                output = destination.open(first.bytes());
                started = true;
            }
            if (last != null) {
                output.write(last);
            }
        } catch (DcException expected) {
            if (started) {
                throw new IOException("Commerce export transfer failed", expected);
            }
            throw expected;
        } catch (RuntimeException failure) {
            if (started) {
                throw new IOException("Commerce export transfer failed", failure);
            }
            throw unavailable();
        }
    }

    private static IOException badLength(boolean started) {
        if (!started) {
            throw unavailable();
        }
        return new IOException("Commerce export does not match its declared length");
    }

    private static Flux<DownloadFrame> downloadFrames(ClientResponse response) {
        return Flux.<DownloadFrame>just(new DownloadStart(downloadSize(response)))
                .concatWith(response.bodyToFlux(byte[].class).map(DownloadChunk::new));
    }

    private static long downloadSize(ClientResponse response) {
        var headers = response.headers().asHttpHeaders();
        if (!"v1".equals(headers.getFirst("X-CE-Order-Export-Download"))) {
            throw unavailable();
        }
        switch (response.statusCode().value()) {
            case 404: throw new DcException(DcErrorCode.NOT_FOUND);
            case 409: throw new DcException(DcErrorCode.CONFLICT);
            case 200: break;
            default: throw unavailable();
        }
        var type = headers.getContentType();
        long bytes = headers.getContentLength();
        String encoding = headers.getFirst(HttpHeaders.CONTENT_ENCODING);
        if (bytes < 0 || type == null || !CSV.includes(type) || !StandardCharsets.UTF_8.equals(type.getCharset())
                || (encoding != null && !"identity".equalsIgnoreCase(encoding))) {
            throw unavailable();
        }
        return bytes;
    }

    private UriComponentsBuilder scopedUri(TransactionScope scope) {
        if (endpoint == null) {
            throw unavailable();
        }
        var builder = UriComponentsBuilder.fromUri(endpoint).replacePath(JOB_PATH)
                .queryParam("tenant", "{tenant}").queryParam("maison", "{maison}")
                .queryParam("market", "{market}").queryParam("seller", "{seller}");
        return UriComponentsBuilder.fromUri(builder.encode().buildAndExpand(scope.tenantId().value(), scope.maisonId().value(),
                scope.marketId().value(), scope.sellingLegalEntityId().value()).toUri());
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

    private static Duration parseIdleTimeout(String configured) {
        try {
            Duration value = DurationStyle.detectAndParse(configured);
            return value.isNegative() || value.isZero() ? null : value;
        } catch (IllegalArgumentException | ArithmeticException failure) {
            return null;
        }
    }

    record PrivatePage(List<Job> data, Integer page, Integer size, Long total) {}
    private sealed interface DownloadFrame permits DownloadStart, DownloadChunk {}
    private record DownloadStart(long bytes) implements DownloadFrame {}
    private record DownloadChunk(byte[] bytes) implements DownloadFrame {}
}
