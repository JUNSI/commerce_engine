package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.approval.*;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ApprovalAdminClient {

    private static final String DEPENDENCY = "Approval service (admin-domain-service)";

    @GrpcClient("admin-domain-service")
    private ApprovalAdminServiceGrpc.ApprovalAdminServiceBlockingStub approvalStub;

    public List<Approval> listApprovals(int page, int size, String status) {
        try {
            ListApprovalsRequest.Builder builder = ListApprovalsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            return approvalStub.listApprovals(builder.build()).getApprovalsList();
        } catch (Exception e) {
            throw unavailable("list approvals", e);
        }
    }

    public Approval getApproval(Long id) {
        try {
            GetApprovalRequest req = GetApprovalRequest.newBuilder().setId(id).build();
            return approvalStub.getApproval(req);
        } catch (StatusRuntimeException e) {
            if (isNotFound(e)) {
                return null;
            }
            throw unavailable("get approval " + id, e);
        } catch (Exception e) {
            throw unavailable("get approval " + id, e);
        }
    }

    public List<ApprovalHistory> getApprovalHistory(Long approvalId) {
        try {
            GetApprovalHistoryRequest req = GetApprovalHistoryRequest.newBuilder().setApprovalId(approvalId).build();
            return approvalStub.getApprovalHistory(req).getHistoryList();
        } catch (StatusRuntimeException e) {
            if (isNotFound(e)) {
                return List.of();
            }
            throw unavailable("get approval history " + approvalId, e);
        } catch (Exception e) {
            throw unavailable("get approval history " + approvalId, e);
        }
    }

    public Approval createApproval(CreateApprovalRequest req) {
        try {
            return approvalStub.createApproval(req);
        } catch (Exception e) {
            throw unavailable("create approval", e);
        }
    }

    public Approval updateApprovalStatus(Long id, String status, String comment) {
        try {
            UpdateApprovalStatusRequest req = UpdateApprovalStatusRequest.newBuilder()
                    .setId(id)
                    .setStatus(status)
                    .setComment(comment != null ? comment : "")
                    .build();
            return approvalStub.updateApprovalStatus(req);
        } catch (Exception e) {
            throw unavailable("update approval " + id, e);
        }
    }

    public Approval approve(Long id, String approver, String comment) {
        try {
            ApproveRequest req = ApproveRequest.newBuilder()
                    .setId(id)
                    .setApprover(approver != null ? approver : "")
                    .setComment(comment != null ? comment : "")
                    .build();
            return approvalStub.approve(req);
        } catch (Exception e) {
            throw unavailable("approve " + id, e);
        }
    }

    public Approval reject(Long id, String approver, String comment) {
        try {
            RejectRequest req = RejectRequest.newBuilder()
                    .setId(id)
                    .setApprover(approver != null ? approver : "")
                    .setComment(comment != null ? comment : "")
                    .build();
            return approvalStub.reject(req);
        } catch (Exception e) {
            throw unavailable("reject " + id, e);
        }
    }

    private boolean isNotFound(StatusRuntimeException e) {
        return e.getStatus() != null && e.getStatus().getCode() == Status.Code.NOT_FOUND;
    }

    private ExternalDependencyUnavailableException unavailable(String action, Exception e) {
        String detail = e.getMessage() == null || e.getMessage().isBlank()
                ? e.getClass().getSimpleName() : e.getMessage();
        log.warn("Failed to {}: {}", action, detail);
        return new ExternalDependencyUnavailableException(DEPENDENCY, detail, e);
    }
}
