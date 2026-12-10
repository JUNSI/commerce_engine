package com.deepcommerce.admindomain.adapter.grpc;

import com.deepcommerce.admindomain.domain.audit.AuditLogRepository;
import com.deepcommerce.proto.audit.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class AuditAdminGrpcService extends AuditAdminServiceGrpc.AuditAdminServiceImplBase {

    private final AuditLogRepository auditLogRepository;

    @Override
    public void listAuditLogs(ListAuditLogsRequest request, StreamObserver<ListAuditLogsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.admindomain.domain.audit.AuditLog> page;
            boolean hasEntityType = request.getEntityType() != null && !request.getEntityType().isEmpty();
            boolean hasEntityId = request.getEntityId() != null && !request.getEntityId().isEmpty();
            boolean hasOperator = request.getOperator() != null && !request.getOperator().isEmpty();

            if (hasEntityType && hasEntityId) {
                page = auditLogRepository.findByEntityTypeAndEntityId(request.getEntityType(), request.getEntityId(), pr);
            } else if (hasEntityType) {
                page = auditLogRepository.findByEntityType(request.getEntityType(), pr);
            } else if (hasEntityId) {
                page = auditLogRepository.findByEntityId(request.getEntityId(), pr);
            } else if (hasOperator) {
                page = auditLogRepository.findByOperator(request.getOperator(), pr);
            } else {
                page = auditLogRepository.findAll(pr);
            }

            ListAuditLogsResponse.Builder builder = ListAuditLogsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(a -> builder.addLogs(toProto(a)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list audit logs", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getAuditLog(GetAuditLogRequest request, StreamObserver<com.deepcommerce.proto.audit.AuditLog> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.audit.AuditLog auditLog = auditLogRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("AuditLog not found: " + request.getId()));
            responseObserver.onNext(toProto(auditLog));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get audit log {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createAuditLog(CreateAuditLogRequest request, StreamObserver<com.deepcommerce.proto.audit.AuditLog> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.audit.AuditLog a = new com.deepcommerce.admindomain.domain.audit.AuditLog();
            a.setEntityType(request.getEntityType());
            a.setEntityId(request.getEntityId());
            a.setAction(request.getAction());
            a.setOperator(request.getOperator());
            a.setOperatorId(request.getOperatorId());
            a.setBeforeSnapshot(request.getBeforeSnapshot());
            a.setAfterSnapshot(request.getAfterSnapshot());
            a.setIpAddress(request.getIpAddress());
            a.setUserAgent(request.getUserAgent());
            a.setRequestPath(request.getRequestPath());
            a.setTraceId(request.getTraceId());
            a.setResult(request.getResult());
            com.deepcommerce.admindomain.domain.audit.AuditLog saved = auditLogRepository.save(a);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create audit log", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.audit.AuditLog toProto(com.deepcommerce.admindomain.domain.audit.AuditLog a) {
        com.deepcommerce.proto.audit.AuditLog.Builder b = com.deepcommerce.proto.audit.AuditLog.newBuilder()
                .setId(a.getId() != null ? a.getId() : 0L)
                .setEntityType(a.getEntityType() != null ? a.getEntityType() : "")
                .setEntityId(a.getEntityId() != null ? a.getEntityId() : "")
                .setAction(a.getAction() != null ? a.getAction() : "");
        if (a.getOperator() != null) b.setOperator(a.getOperator());
        if (a.getOperatorId() != null) b.setOperatorId(a.getOperatorId());
        if (a.getBeforeSnapshot() != null) b.setBeforeSnapshot(a.getBeforeSnapshot());
        if (a.getAfterSnapshot() != null) b.setAfterSnapshot(a.getAfterSnapshot());
        if (a.getIpAddress() != null) b.setIpAddress(a.getIpAddress());
        if (a.getUserAgent() != null) b.setUserAgent(a.getUserAgent());
        if (a.getRequestPath() != null) b.setRequestPath(a.getRequestPath());
        if (a.getTraceId() != null) b.setTraceId(a.getTraceId());
        if (a.getResult() != null) b.setResult(a.getResult());
        if (a.getCreatedAt() != null) b.setCreatedAt(a.getCreatedAt().toString());
        return b.build();
    }
}
