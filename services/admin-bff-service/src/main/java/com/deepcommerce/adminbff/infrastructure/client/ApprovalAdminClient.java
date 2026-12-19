package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.approval.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ApprovalAdminClient {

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
            log.warn("Failed to list approvals: {}", e.getMessage());
            return List.of();
        }
    }

    public Approval getApproval(Long id) {
        try {
            GetApprovalRequest req = GetApprovalRequest.newBuilder().setId(id).build();
            return approvalStub.getApproval(req);
        } catch (Exception e) {
            log.warn("Failed to get approval: {}", e.getMessage());
            return null;
        }
    }

    public List<ApprovalHistory> getApprovalHistory(Long approvalId) {
        try {
            GetApprovalHistoryRequest req = GetApprovalHistoryRequest.newBuilder().setApprovalId(approvalId).build();
            return approvalStub.getApprovalHistory(req).getHistoryList();
        } catch (Exception e) {
            log.warn("Failed to get approval history: {}", e.getMessage());
            return List.of();
        }
    }
}
