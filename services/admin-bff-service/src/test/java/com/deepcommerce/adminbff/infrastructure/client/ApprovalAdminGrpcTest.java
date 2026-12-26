package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.approval.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class ApprovalAdminGrpcTest extends AdminGrpcContract<ApprovalAdminClient> {
    ApprovalAdminGrpcTest() {
        super(new ApprovalAdminClient(), ApprovalAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listApprovals() throws IOException {
        var request = ListApprovalsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN").build();
        var first = Approval.newBuilder().setId(431L).build();
        var second = Approval.newBuilder().setId(207L).build();
        var reply = ListApprovalsResponse.newBuilder()
                .addApprovals(first).addApprovals(second).build();
        check(ApprovalAdminServiceGrpc.getListApprovalsMethod(), request, reply,
                () -> client.listApprovals(3, 17, "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void getApproval() throws IOException {
        var request = GetApprovalRequest.newBuilder().setId(431L).build();
        var reply = Approval.newBuilder().setId(431L).build();
        check(ApprovalAdminServiceGrpc.getGetApprovalMethod(), request, reply,
                () -> client.getApproval(431L),
                reply, null);
    }

    @Test
    void getApprovalHistory() throws IOException {
        var request = GetApprovalHistoryRequest.newBuilder().setApprovalId(431L).build();
        var first = ApprovalHistory.newBuilder().setId(431L).build();
        var second = ApprovalHistory.newBuilder().setId(207L).build();
        var reply = ListApprovalHistoryResponse.newBuilder()
                .addHistory(first).addHistory(second).build();
        check(ApprovalAdminServiceGrpc.getGetApprovalHistoryMethod(), request, reply,
                () -> client.getApprovalHistory(431L),
                List.of(first, second), List.of());
    }

    @Test
    void createApproval() throws IOException {
        var request = CreateApprovalRequest.newBuilder().setApprovalNo("approval-no-31")
                .setType("type-31").setTargetType("target-type-31").setTargetNo("target-no-31").build();
        var reply = Approval.newBuilder().setId(431L).build();
        check(ApprovalAdminServiceGrpc.getCreateApprovalMethod(), request, reply,
                () -> client.createApproval(request),
                reply, null);
    }

    @Test
    void updateApprovalStatus() throws IOException {
        var request = UpdateApprovalStatusRequest.newBuilder().setId(431L).setStatus("OPEN")
                .setComment("comment-31").build();
        var reply = Approval.newBuilder().setId(431L).build();
        check(ApprovalAdminServiceGrpc.getUpdateApprovalStatusMethod(), request, reply,
                () -> client.updateApprovalStatus(431L, "OPEN", "comment-31"),
                reply, null);
    }

    @Test
    void approve() throws IOException {
        var request = ApproveRequest.newBuilder().setId(431L).setApprover("approver-31")
                .setComment("comment-31").build();
        var reply = Approval.newBuilder().setId(431L).build();
        check(ApprovalAdminServiceGrpc.getApproveMethod(), request, reply,
                () -> client.approve(431L, "approver-31", "comment-31"),
                reply, null);
    }

    @Test
    void reject() throws IOException {
        var request = RejectRequest.newBuilder().setId(431L).setApprover("approver-31")
                .setComment("comment-31").build();
        var reply = Approval.newBuilder().setId(431L).build();
        check(ApprovalAdminServiceGrpc.getRejectMethod(), request, reply,
                () -> client.reject(431L, "approver-31", "comment-31"),
                reply, null);
    }
}
