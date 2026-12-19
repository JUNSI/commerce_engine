package com.deepcommerce.cart.adapter.grpc;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Captures trusted inbound gRPC metadata so cart ownership is derived from the caller
 * scope, never from the requested cart itself.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GrpcMetadataInterceptor implements ServerInterceptor {

    static final Context.Key<Metadata> METADATA_KEY = Context.key("grpc-metadata");

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        Context ctx = Context.current().withValue(METADATA_KEY, headers);
        return Contexts.interceptCall(ctx, call, headers, next);
    }
}
