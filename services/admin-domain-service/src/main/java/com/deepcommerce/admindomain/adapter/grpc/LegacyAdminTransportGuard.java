package com.deepcommerce.admindomain.adapter.grpc;

import com.deepcommerce.proto.approval.ApprovalAdminServiceGrpc;
import com.deepcommerce.proto.audit.AuditAdminServiceGrpc;
import com.deepcommerce.proto.recon.ReconciliationAdminServiceGrpc;
import com.deepcommerce.proto.workitem.WorkItemAdminServiceGrpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import java.util.Set;
import net.devh.boot.grpc.server.interceptor.GrpcGlobalServerInterceptor;

/**
 * Standalone history compatibility does not authorize RPCs. These legacy contracts have
 * no verified actor or sales scope. Do not use client metadata as an authorization source.
 */
@GrpcGlobalServerInterceptor
public final class LegacyAdminTransportGuard implements ServerInterceptor {
    private static final Set<String> LEGACY_SERVICES = Set.of(
            ApprovalAdminServiceGrpc.SERVICE_NAME,
            AuditAdminServiceGrpc.SERVICE_NAME,
            ReconciliationAdminServiceGrpc.SERVICE_NAME,
            WorkItemAdminServiceGrpc.SERVICE_NAME);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        if (LEGACY_SERVICES.contains(call.getMethodDescriptor().getServiceName())) {
            call.close(Status.PERMISSION_DENIED.withDescription("Legacy Admin RPC is not authorized"), new Metadata());
            return new ServerCall.Listener<>() {};
        }
        return next.startCall(call, headers);
    }
}
