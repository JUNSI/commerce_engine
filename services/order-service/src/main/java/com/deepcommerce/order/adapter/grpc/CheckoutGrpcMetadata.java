package com.deepcommerce.order.adapter.grpc;

import com.deepcommerce.proto.order.OrderServiceGrpc;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import org.springframework.stereotype.Component;

/** Carries only the metadata needed for create-draft forwarding to the verified writer. */
@Component
public class CheckoutGrpcMetadata implements ServerInterceptor {
    static final Context.Key<String> AUTHORIZATION = Context.key("checkout.authorization");
    static final Context.Key<String> IDEMPOTENCY_KEY = Context.key("checkout.idempotency");

    @Override
    public <R, S> ServerCall.Listener<R> interceptCall(ServerCall<R, S> call, Metadata headers, ServerCallHandler<R, S> next) {
        if (!OrderServiceGrpc.getCreateDraftMethod().getFullMethodName().equals(call.getMethodDescriptor().getFullMethodName())) {
            return next.startCall(call, headers);
        }
        var context = Context.current().withValues(AUTHORIZATION, single(headers, "authorization"),
                IDEMPOTENCY_KEY, single(headers, "idempotency-key"));
        return Contexts.interceptCall(context, call, headers, next);
    }

    private static String single(Metadata headers, String name) {
        var values = headers.getAll(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER));
        if (values == null) return null;
        var iterator = values.iterator();
        String value = iterator.next();
        return iterator.hasNext() ? null : value;
    }
}
