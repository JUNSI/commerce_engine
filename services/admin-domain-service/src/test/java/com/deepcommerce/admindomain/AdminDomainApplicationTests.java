package com.deepcommerce.admindomain;

import com.deepcommerce.admindomain.adapter.grpc.ApprovalAdminGrpcService;
import com.deepcommerce.admindomain.adapter.grpc.ReconciliationAdminGrpcService;
import com.deepcommerce.admindomain.adapter.grpc.WorkItemAdminGrpcService;
import com.deepcommerce.proto.approval.*;
import com.deepcommerce.proto.audit.AuditAdminServiceGrpc;
import com.deepcommerce.proto.recon.*;
import com.deepcommerce.proto.workitem.*;
import io.grpc.CallOptions;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import com.deepcommerce.admindomain.domain.audit.AuditLogRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import jakarta.persistence.EntityManagerFactory;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "grpc.server.address=127.0.0.1"
})
class AdminDomainApplicationTests extends AbstractIntegrationTest {
    // net.devh 2.15 uses the removed Spring SocketUtils when configured with port zero.
    @org.springframework.test.context.DynamicPropertySource
    static void grpcPort(org.springframework.test.context.DynamicPropertyRegistry registry) {
        int port = org.springframework.test.util.TestSocketUtils.findAvailableTcpPort();
        registry.add("grpc.server.port", () -> port);
    }

    @Test
    void contextLoads(@Autowired Flyway flyway, @Autowired EntityManagerFactory factory,
                      @Autowired AuditLogRepository audit) {
        flyway.validate();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
        factory.unwrap(SessionFactory.class).getSchemaManager().validateMappedObjects();
        assertThat(audit.count()).isZero();
    }

    @Test
    void legacyAdminTransportRejectsAllUnscopedCalls(@Value("${grpc.server.port}") int port) throws Exception {
        var headers = new Metadata();
        headers.put(Metadata.Key.of("x-tenant-id", Metadata.ASCII_STRING_MARSHALLER), "claimed");
        headers.put(Metadata.Key.of("x-operator-id", Metadata.ASCII_STRING_MARSHALLER), "admin");
        var channel = ManagedChannelBuilder.forAddress("127.0.0.1", port).usePlaintext()
                .intercept(MetadataUtils.newAttachHeadersInterceptor(headers)).build();
        try {
            for (var service : List.of(ApprovalAdminServiceGrpc.getServiceDescriptor(),
                    WorkItemAdminServiceGrpc.getServiceDescriptor(), ReconciliationAdminServiceGrpc.getServiceDescriptor(),
                    AuditAdminServiceGrpc.getServiceDescriptor())) {
                assertThat(service.getMethods()).isNotEmpty();
                for (var method : service.getMethods()) {
                    verifyDenied(channel, method);
                }
            }
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static <T> void verifyDenied(io.grpc.Channel channel, MethodDescriptor<T, ?> method) {
        var request = method.getRequestMarshaller().parse(new ByteArrayInputStream(new byte[0]));
        var failure = org.junit.jupiter.api.Assertions.assertThrows(StatusRuntimeException.class,
                () -> ClientCalls.blockingUnaryCall(channel, method,
                        CallOptions.DEFAULT.withDeadlineAfter(5, TimeUnit.SECONDS), request), method.getFullMethodName());
        assertThat(failure.getStatus().getCode()).as(method.getFullMethodName()).isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    // Exercise the compatibility readers in-process, without exposing them as authorized RPCs.
    @Test
    @Transactional
    void legacyApprovalHistoryRetainsReferencesWithoutGrantingApproval(
            @Autowired JdbcTemplate jdbc, @Autowired ApprovalAdminGrpcService service) {
        jdbc.update("""
                INSERT INTO approvals(id,approval_no,type,target_type,target_no,requester,status,requested_at)
                VALUES (101,'legacy-1','change','config','C-1','requester','PENDING','2026-10-01 12:00:00'),
                       (102,'legacy-2','change','config','C-2','requester','REJECTED',NULL)
                """);
        jdbc.update("""
                INSERT INTO approval_history(approval_id,from_status,to_status,operator,operator_role,comment)
                VALUES (101,'DRAFT','PENDING','requester','reviewer','first'),
                       (102,'PENDING','REJECTED','other','reviewer','unrelated')
                """);
        ListApprovalsResponse page = unary(out -> service.listApprovals(
                ListApprovalsRequest.newBuilder().setStatus("PENDING").setSize(1).build(), out));
        assertThat(page.getTotal()).isEqualTo(1);
        Approval item = unary(out -> service.getApproval(GetApprovalRequest.newBuilder().setId(101).build(), out));
        assertThat(page.getApprovalsList()).containsExactly(item);
        assertThat(item.getTargetNo()).isEqualTo("C-1");
        assertThat(item.getStatus()).isEqualTo("PENDING");
        assertThat(item.getRequestedAt()).isEqualTo("2026-10-01T12:00");
        ListApprovalHistoryResponse history = unary(out -> service.getApprovalHistory(
                GetApprovalHistoryRequest.newBuilder().setApprovalId(101).build(), out));
        assertThat(history.getHistoryCount()).isEqualTo(1);
        assertThat(history.getHistory(0).getApprovalId()).isEqualTo(item.getId());
        assertThat(history.getHistory(0).getComment()).isEqualTo("first");
        assertThat(history.getHistory(0).getToStatus()).isEqualTo(item.getStatus());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approvals WHERE status='APPROVED'", Integer.class)).isZero();
    }

    @Test
    @Transactional
    void historicalDifferencesRetainFourPlacesAndOriginalReferences(
            @Autowired JdbcTemplate jdbc, @Autowired ReconciliationAdminGrpcService service) {
        jdbc.update("""
                INSERT INTO reconciliation_records(id,reconciliation_no,order_no,payment_no,platform_amount,
                                                    channel_amount,diff_amount,status)
                VALUES (103,'recon-A','order-A','pay-A',123.4500,123.4567,-0.0067,'OPEN'),
                       (104,'recon-B','order-B','pay-B',0,0,0,'CLOSED')
                """);
        ListReconciliationRecordsResponse page = unary(out -> service.listReconciliationRecords(
                ListReconciliationRecordsRequest.newBuilder().setStatus("OPEN").build(), out));
        assertThat(page.getTotal()).isEqualTo(1);
        ReconciliationRecord item = unary(out -> service.getReconciliationRecord(
                GetReconciliationRecordRequest.newBuilder().setId(103).build(), out));
        assertThat(page.getRecordsList()).containsExactly(item);
        assertThat(item.getPlatformAmount()).isEqualTo("123.4500");
        assertThat(item.getChannelAmount()).isEqualTo("123.4567");
        assertThat(item.getDiffAmount()).isEqualTo("-0.0067");
        assertThat(item.getOrderNo()).isEqualTo("order-A");
        assertThat(item.getPaymentNo()).isEqualTo("pay-A");
        assertThat(item.getConfirmedBy()).isEmpty();
        assertThat(item.getClosedAt()).isEmpty();
    }

    @Test
    @Transactional
    void workHistoryDoesNotClaimOrUnlockRows(@Autowired JdbcTemplate jdbc, @Autowired WorkItemAdminGrpcService service) {
        jdbc.update("""
                INSERT INTO work_items(id,work_id,resource_type,resource_id,action_type,priority,status,title,lock_holder)
                VALUES (105,'work-A','order','order-A','review','P1','OPEN','manual review','locked'),
                       (106,'work-B','order','order-B','review','P2','CLOSED','closed',NULL)
                """);
        ListWorkItemsResponse page = unary(out -> service.listWorkItems(
                ListWorkItemsRequest.newBuilder().addStatus("OPEN").setSize(1).build(), out));
        assertThat(page.getTotal()).isEqualTo(1);
        WorkItem item = unary(out -> service.getWorkItem(GetWorkItemRequest.newBuilder().setId(105).build(), out));
        assertThat(page.getWorkItemsList()).containsExactly(item);
        assertThat(item.getResourceId()).isEqualTo("order-A");
        assertThat(item.getWorkId()).isEqualTo("work-A");
        assertThat(item.getLockHolder()).isEqualTo("locked");
        assertThat(jdbc.queryForObject("SELECT lock_holder FROM work_items WHERE id=105", String.class)).isEqualTo("locked");
    }

    private static <T> T unary(Consumer<StreamObserver<T>> call) {
        var values = new java.util.ArrayList<T>();
        var completed = new java.util.concurrent.atomic.AtomicBoolean();
        call.accept(new StreamObserver<>() {
            @Override public void onNext(T value) { values.add(value); }
            @Override public void onCompleted() { completed.set(true); }
            @Override public void onError(Throwable error) { throw new AssertionError(error); }
        });
        assertThat(completed).isTrue();
        assertThat(values).hasSize(1);
        return values.get(0);
    }
}
