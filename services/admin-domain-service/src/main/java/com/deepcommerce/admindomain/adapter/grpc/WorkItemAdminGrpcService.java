package com.deepcommerce.admindomain.adapter.grpc;


import com.deepcommerce.admindomain.domain.workitem.WorkItemRepository;
import com.deepcommerce.proto.workitem.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class WorkItemAdminGrpcService extends WorkItemAdminServiceGrpc.WorkItemAdminServiceImplBase {

    private final WorkItemRepository workItemRepository;

    @Override
    public void listWorkItems(ListWorkItemsRequest request, StreamObserver<ListWorkItemsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.admindomain.domain.workitem.WorkItem> page;
            List<String> statusList = request.getStatusList();
            if (statusList != null && !statusList.isEmpty()) {
                page = workItemRepository.findByStatusIn(statusList, pr);
            } else {
                page = workItemRepository.findAll(pr);
            }
            ListWorkItemsResponse.Builder builder = ListWorkItemsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(w -> builder.addWorkItems(toProto(w)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list work items", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getWorkItem(GetWorkItemRequest request, StreamObserver<com.deepcommerce.proto.workitem.WorkItem> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.workitem.WorkItem workItem = workItemRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("WorkItem not found: " + request.getId()));
            responseObserver.onNext(toProto(workItem));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get work item {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void claimWorkItem(ClaimWorkItemRequest request, StreamObserver<com.deepcommerce.proto.workitem.WorkItem> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.workitem.WorkItem w = workItemRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("WorkItem not found: " + request.getId()));
            w.setAssignee(request.getAssignee());
            w.setLockHolder(request.getAssignee());
            w.setLockExpiredAt(LocalDateTime.now().plusHours(2));
            w.setStatus("CLAIMED");
            com.deepcommerce.admindomain.domain.workitem.WorkItem saved = workItemRepository.save(w);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to claim work item {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void completeWorkItem(CompleteWorkItemRequest request, StreamObserver<com.deepcommerce.proto.workitem.WorkItem> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.workitem.WorkItem w = workItemRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("WorkItem not found: " + request.getId()));
            w.setStatus("COMPLETED");
            w.setLockHolder(null);
            w.setLockExpiredAt(null);
            com.deepcommerce.admindomain.domain.workitem.WorkItem saved = workItemRepository.save(w);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to complete work item {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void cancelWorkItem(CancelWorkItemRequest request, StreamObserver<com.deepcommerce.proto.workitem.WorkItem> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.workitem.WorkItem w = workItemRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("WorkItem not found: " + request.getId()));
            w.setStatus("CANCELLED");
            w.setLockHolder(null);
            w.setLockExpiredAt(null);
            com.deepcommerce.admindomain.domain.workitem.WorkItem saved = workItemRepository.save(w);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to cancel work item {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createWorkItem(CreateWorkItemRequest request, StreamObserver<com.deepcommerce.proto.workitem.WorkItem> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.workitem.WorkItem w = new com.deepcommerce.admindomain.domain.workitem.WorkItem();
            w.setWorkId(request.getWorkId());
            w.setResourceType(request.getResourceType());
            w.setResourceId(request.getResourceId());
            w.setActionType(request.getActionType());
            w.setPriority(request.getPriority());
            w.setTitle(request.getTitle());
            w.setDescription(request.getDescription());
            w.setRequiredRoles(request.getRequiredRoles());
            w.setStatus("PENDING");
            com.deepcommerce.admindomain.domain.workitem.WorkItem saved = workItemRepository.save(w);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create work item", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.workitem.WorkItem toProto(com.deepcommerce.admindomain.domain.workitem.WorkItem w) {
        com.deepcommerce.proto.workitem.WorkItem.Builder b = com.deepcommerce.proto.workitem.WorkItem.newBuilder()
                .setId(w.getId() != null ? w.getId() : 0L)
                .setWorkId(w.getWorkId() != null ? w.getWorkId() : "")
                .setResourceType(w.getResourceType() != null ? w.getResourceType() : "")
                .setResourceId(w.getResourceId() != null ? w.getResourceId() : "")
                .setActionType(w.getActionType() != null ? w.getActionType() : "")
                .setPriority(w.getPriority() != null ? w.getPriority() : "")
                .setStatus(w.getStatus() != null ? w.getStatus() : "")
                .setTitle(w.getTitle() != null ? w.getTitle() : "");
        if (w.getSlaDeadline() != null) b.setSlaDeadline(w.getSlaDeadline().toString());
        if (w.getAssignee() != null) b.setAssignee(w.getAssignee());
        if (w.getLockHolder() != null) b.setLockHolder(w.getLockHolder());
        if (w.getLockExpiredAt() != null) b.setLockExpiredAt(w.getLockExpiredAt().toString());
        if (w.getRequiredRoles() != null) b.setRequiredRoles(w.getRequiredRoles());
        if (w.getDescription() != null) b.setDescription(w.getDescription());
        if (w.getCreatedAt() != null) b.setCreatedAt(w.getCreatedAt().toString());
        if (w.getUpdatedAt() != null) b.setUpdatedAt(w.getUpdatedAt().toString());
        return b.build();
    }
}
