package com.deepcommerce.cart.adapter.grpc;

import io.grpc.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Interceptor that copies inbound gRPC metadata into the gRPC Context
 * so service implementations can access caller headers without touching
 * the target cart ownership.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GrpcMetadataInterceptor implements ServerInterceptor {

    static final Context.Key<Metadata> METADATA_KEY = Context.key("grpc-metadata");

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {
        Context ctx = Context.current().withValue(METADATA_KEY, headers);
        return Contexts.interceptCall(ctx, call, headers, next);
    }
}
