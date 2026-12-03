package com.deepcommerce.platform.jwt;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Sends an authorization only to a previously validated verifier endpoint. */
public final class IdentityVerificationHttpClient {
    private static final Duration DEADLINE = Duration.ofSeconds(2);
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(DEADLINE)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public record Response(int status, byte[] body) {
    }

    public enum TokenStatus { ACTIVE, REVOKED, UNAVAILABLE }

    /** An online verifier confirms, but cannot replace, an already verified signed subject. */
    public TokenStatus status(URI endpoint, String authorization, String verifiedSubject, ObjectMapper mapper) {
        var response = verify(endpoint, authorization).orElse(null);
        if (response == null || (response.status() != 200 && response.status() != 401)) {
            return TokenStatus.UNAVAILABLE;
        }
        try {
            JsonNode identity = mapper.readerFor(JsonNode.class)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(response.body());
            if (identity == null || !identity.isObject() || !identity.path("active").isBoolean()) {
                return TokenStatus.UNAVAILABLE;
            }
            boolean active = identity.path("active").booleanValue();
            if (response.status() == 200 && active && verifiedSubject.equals(identity.path("sub").textValue())) {
                return TokenStatus.ACTIVE;
            }
            String reason = identity.path("error").textValue();
            if (response.status() == 401 && !active && reason != null && !reason.isBlank()
                    && !"IDENTITY_UNAVAILABLE".equals(reason) && !"IDENTITY_MISCONFIGURED".equals(reason)) {
                return TokenStatus.REVOKED;
            }
        } catch (IOException failure) {
            return TokenStatus.UNAVAILABLE;
        }
        return TokenStatus.UNAVAILABLE;
    }

    public Optional<Response> verify(URI endpoint, String authorization) {
        final HttpRequest request;
        try {
            request = HttpRequest.newBuilder(endpoint).timeout(DEADLINE)
                    .header("Authorization", authorization)
                    .POST(HttpRequest.BodyPublishers.noBody()).build();
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
        var exchange = client.sendAsync(request, ignored -> new BoundedBody());
        try {
            var response = exchange.get(DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
            return Optional.of(new Response(response.statusCode(), response.body()));
        } catch (InterruptedException interrupted) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (TimeoutException timeout) {
            exchange.cancel(true);
            return Optional.empty();
        } catch (ExecutionException | CancellationException unavailable) {
            return Optional.empty();
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final byte[] bytes = new byte[MAX_RESPONSE_BYTES];
        private Flow.Subscription subscription;
        private int size;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                int length = chunk.remaining();
                if (length > bytes.length - size) {
                    body.completeExceptionally(new IOException("Identity response exceeds size limit"));
                    subscription.cancel();
                    return;
                }
                chunk.get(bytes, size, length);
                size += length;
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable failure) {
            body.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            body.complete(Arrays.copyOf(bytes, size));
        }
    }
}
