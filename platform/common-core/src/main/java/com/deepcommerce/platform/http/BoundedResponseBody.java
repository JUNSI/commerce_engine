package com.deepcommerce.platform.http;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Completes only when the bounded response is read or the transfer is cancelled. */
public final class BoundedResponseBody implements HttpResponse.BodySubscriber<byte[]> {
    private final CompletableFuture<byte[]> body = new CompletableFuture<>();
    private final byte[] bytes;
    private Flow.Subscription subscription;
    private int size;

    public BoundedResponseBody(int maximumBytes) {
        bytes = new byte[maximumBytes];
    }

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
                body.completeExceptionally(new IOException("HTTP response exceeds size limit"));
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
