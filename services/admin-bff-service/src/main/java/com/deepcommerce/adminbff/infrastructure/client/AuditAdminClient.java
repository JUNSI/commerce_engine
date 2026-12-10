package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.audit.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class AuditAdminClient {

    @GrpcClient("admin-domain-service")
    private AuditAdminServiceGrpc.AuditAdminServiceBlockingStub auditStub;

    public List<AuditLog> listAuditLogs(int page, int size, String entityType, String entityId, String operator) {
        try {
            ListAuditLogsRequest.Builder builder = ListAuditLogsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (entityType != null) builder.setEntityType(entityType);
            if (entityId != null) builder.setEntityId(entityId);
            if (operator != null) builder.setOperator(operator);
            return auditStub.listAuditLogs(builder.build()).getLogsList();
        } catch (Exception e) {
            log.warn("Failed to list audit logs: {}", e.getMessage());
            return List.of();
        }
    }

    public AuditLog getAuditLog(Long id) {
        try {
            GetAuditLogRequest req = GetAuditLogRequest.newBuilder().setId(id).build();
            return auditStub.getAuditLog(req);
        } catch (Exception e) {
            log.warn("Failed to get audit log: {}", e.getMessage());
            return null;
        }
    }

    public AuditLog createAuditLog(CreateAuditLogRequest req) {
        try {
            return auditStub.createAuditLog(req);
        } catch (Exception e) {
            log.warn("Failed to create audit log: {}", e.getMessage());
            return null;
        }
    }
}
