package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.workitem.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class WorkItemAdminGrpcTest extends AdminGrpcContract<WorkItemAdminClient> {
    WorkItemAdminGrpcTest() {
        super(new WorkItemAdminClient(), WorkItemAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listWorkItems() throws IOException {
        var request = ListWorkItemsRequest.newBuilder().setPage(3).setSize(17)
                .addAllStatus(List.of("OPEN", "PENDING")).build();
        var first = WorkItem.newBuilder().setId(431L).build();
        var second = WorkItem.newBuilder().setId(207L).build();
        var reply = ListWorkItemsResponse.newBuilder()
                .addWorkItems(first).addWorkItems(second).build();
        check(WorkItemAdminServiceGrpc.getListWorkItemsMethod(), request, reply,
                () -> client.listWorkItems(3, 17, List.of("OPEN", "PENDING")),
                List.of(first, second), List.of());
    }

    @Test
    void getWorkItem() throws IOException {
        var request = GetWorkItemRequest.newBuilder().setId(431L).build();
        var reply = WorkItem.newBuilder().setId(431L).build();
        check(WorkItemAdminServiceGrpc.getGetWorkItemMethod(), request, reply,
                () -> client.getWorkItem(431L),
                reply, null);
    }

    @Test
    void claimWorkItem() throws IOException {
        var request = ClaimWorkItemRequest.newBuilder().setId(431L).setAssignee("assignee-31").build();
        var reply = WorkItem.newBuilder().setId(431L).build();
        check(WorkItemAdminServiceGrpc.getClaimWorkItemMethod(), request, reply,
                () -> client.claimWorkItem(431L, "assignee-31"),
                reply, null);
    }

    @Test
    void completeWorkItem() throws IOException {
        var request = CompleteWorkItemRequest.newBuilder().setId(431L).setResult("result-31").build();
        var reply = WorkItem.newBuilder().setId(431L).build();
        check(WorkItemAdminServiceGrpc.getCompleteWorkItemMethod(), request, reply,
                () -> client.completeWorkItem(431L, "result-31"),
                reply, null);
    }

    @Test
    void cancelWorkItem() throws IOException {
        var request = CancelWorkItemRequest.newBuilder().setId(431L).setReason("reason-31").build();
        var reply = WorkItem.newBuilder().setId(431L).build();
        check(WorkItemAdminServiceGrpc.getCancelWorkItemMethod(), request, reply,
                () -> client.cancelWorkItem(431L, "reason-31"),
                reply, null);
    }

    @Test
    void createWorkItem() throws IOException {
        var request = CreateWorkItemRequest.newBuilder().setWorkId("work-id-31")
                .setResourceType("resource-type-31").setResourceId("resource-id-31")
                .setActionType("action-type-31").build();
        var reply = WorkItem.newBuilder().setId(431L).build();
        check(WorkItemAdminServiceGrpc.getCreateWorkItemMethod(), request, reply,
                () -> client.createWorkItem(request),
                reply, null);
    }
}
