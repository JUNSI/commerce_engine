package com.deepcommerce.saga.infrastructure.grpc;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Authenticates gRPC admin calls to the Saga definition facade. The caller must present the
 * shared internal service token plus a non-empty operator identity; the fixed "grpc-caller"
 * identity is never used as an approval actor while enforcement is enabled.
 */
@Component
public class SagaGrpcAuthInterceptor implements ServerInterceptor {

    public static final Context.Key<String> ACTOR_KEY = Context.key("ce.saga.grpc.actor");
    public static final Context.Key<String> ROLES_KEY = Context.key("ce.saga.grpc.roles");
    private static final Metadata.Key<String> TOKEN_KEY =
            Metadata.Key.of("x-internal-service-token", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> OPERATOR_KEY =
            Metadata.Key.of("x-operator", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> ROLES_HEADER_KEY =
            Metadata.Key.of("x-user-roles", Metadata.ASCII_STRING_MARSHALLER);

    @Value("${ce.saga.governance.auth.enabled:true}")
    private boolean authEnabled = true;

    @Value("${ce.saga.governance.internal-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalToken = "";

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        String service = call.getMethodDescriptor().getServiceName();
        boolean governance = service != null && service.contains("SagaDefinitionAdminService");
        if (!governance || !authEnabled) {
            String actor = headers.get(OPERATOR_KEY);
            Context context = Context.current()
                    .withValue(ACTOR_KEY, actor == null || actor.isBlank() ? "grpc-caller" : actor.trim())
                    .withValue(ROLES_KEY, "sys_admin");
            return Contexts.interceptCall(context, call, headers, next);
        }
        String token = headers.get(TOKEN_KEY);
        String actor = headers.get(OPERATOR_KEY);
        if (token == null || internalToken == null || internalToken.isBlank()
                || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                internalToken.getBytes(StandardCharsets.UTF_8))) {
            call.close(Status.UNAUTHENTICATED.withDescription(
                    "Valid internal service token is required for Saga definition admin gRPC"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        if (actor == null || actor.isBlank()) {
            call.close(Status.UNAUTHENTICATED.withDescription(
                    "Operator identity metadata is required for Saga definition admin gRPC"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        String roles = headers.get(ROLES_HEADER_KEY);
        Context context = Context.current()
                .withValue(ACTOR_KEY, actor.trim())
                .withValue(ROLES_KEY, roles == null ? "" : roles);
        return Contexts.interceptCall(context, call, headers, next);
    }
}
