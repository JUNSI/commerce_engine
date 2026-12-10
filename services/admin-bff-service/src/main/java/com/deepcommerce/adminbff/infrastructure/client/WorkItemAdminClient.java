package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.workitem.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class WorkItemAdminClient {

    @GrpcClient("admin-domain-service")
    private WorkItemAdminServiceGrpc.WorkItemAdminServiceBlockingStub workItemStub;

    public List<WorkItem> listWorkItems(int page, int size, List<String> status) {
        try {
            ListWorkItemsRequest.Builder builder = ListWorkItemsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.addAllStatus(status);
            return workItemStub.listWorkItems(builder.build()).getWorkItemsList();
        } catch (Exception e) {
            log.warn("Failed to list work items: {}", e.getMessage());
            return List.of();
        }
    }

    public WorkItem getWorkItem(Long id) {
        try {
            GetWorkItemRequest req = GetWorkItemRequest.newBuilder().setId(id).build();
            return workItemStub.getWorkItem(req);
        } catch (Exception e) {
            log.warn("Failed to get work item: {}", e.getMessage());
            return null;
        }
    }

    public WorkItem claimWorkItem(Long id, String assignee) {
        try {
            ClaimWorkItemRequest req = ClaimWorkItemRequest.newBuilder()
                    .setId(id)
                    .setAssignee(assignee != null ? assignee : "")
                    .build();
            return workItemStub.claimWorkItem(req);
        } catch (Exception e) {
            log.warn("Failed to claim work item: {}", e.getMessage());
            return null;
        }
    }

    public WorkItem completeWorkItem(Long id, String result) {
        try {
            CompleteWorkItemRequest req = CompleteWorkItemRequest.newBuilder()
                    .setId(id)
                    .setResult(result != null ? result : "")
                    .build();
            return workItemStub.completeWorkItem(req);
        } catch (Exception e) {
            log.warn("Failed to complete work item: {}", e.getMessage());
            return null;
        }
    }

    public WorkItem cancelWorkItem(Long id, String reason) {
        try {
            CancelWorkItemRequest req = CancelWorkItemRequest.newBuilder()
                    .setId(id)
                    .setReason(reason != null ? reason : "")
                    .build();
            return workItemStub.cancelWorkItem(req);
        } catch (Exception e) {
            log.warn("Failed to cancel work item: {}", e.getMessage());
            return null;
        }
    }

    public WorkItem createWorkItem(CreateWorkItemRequest req) {
        try {
            return workItemStub.createWorkItem(req);
        } catch (Exception e) {
            log.warn("Failed to create work item: {}", e.getMessage());
            return null;
        }
    }
}
