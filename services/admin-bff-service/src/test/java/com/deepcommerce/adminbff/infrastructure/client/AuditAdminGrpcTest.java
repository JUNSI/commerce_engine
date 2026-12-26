package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.audit.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class AuditAdminGrpcTest extends AdminGrpcContract<AuditAdminClient> {
    AuditAdminGrpcTest() {
        super(new AuditAdminClient(), AuditAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listAuditLogs() throws IOException {
        var request = ListAuditLogsRequest.newBuilder().setPage(3).setSize(17)
                .setEntityType("entity-type-31").setEntityId("entity-id-31")
                .setOperator("operator-31").build();
        var first = AuditLog.newBuilder().setId(431L).build();
        var second = AuditLog.newBuilder().setId(207L).build();
        var reply = ListAuditLogsResponse.newBuilder()
                .addLogs(first).addLogs(second).build();
        check(AuditAdminServiceGrpc.getListAuditLogsMethod(), request, reply,
                () -> client.listAuditLogs(3, 17, "entity-type-31", "entity-id-31", "operator-31"),
                List.of(first, second), List.of());
    }

    @Test
    void getAuditLog() throws IOException {
        var request = GetAuditLogRequest.newBuilder().setId(431L).build();
        var reply = AuditLog.newBuilder().setId(431L).build();
        check(AuditAdminServiceGrpc.getGetAuditLogMethod(), request, reply,
                () -> client.getAuditLog(431L),
                reply, null);
    }

    @Test
    void createAuditLog() throws IOException {
        var request = CreateAuditLogRequest.newBuilder().setEntityType("entity-type-31")
                .setEntityId("entity-id-31").setAction("action-31").setOperator("operator-31").build();
        var reply = AuditLog.newBuilder().setId(431L).build();
        check(AuditAdminServiceGrpc.getCreateAuditLogMethod(), request, reply,
                () -> client.createAuditLog(request),
                reply, null);
    }
}
