package com.deepcommerce.admindomain.adapter.grpc;



import com.deepcommerce.admindomain.domain.approval.ApprovalHistoryRepository;
import com.deepcommerce.admindomain.domain.approval.ApprovalRepository;
import com.deepcommerce.proto.approval.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ApprovalAdminGrpcService extends ApprovalAdminServiceGrpc.ApprovalAdminServiceImplBase {

    private final ApprovalRepository approvalRepository;
    private final ApprovalHistoryRepository approvalHistoryRepository;

    @Override
    public void listApprovals(ListApprovalsRequest request, StreamObserver<ListApprovalsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.admindomain.domain.approval.Approval> page;
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                page = approvalRepository.findByStatus(request.getStatus(), pr);
            } else {
                page = approvalRepository.findAll(pr);
            }
            ListApprovalsResponse.Builder builder = ListApprovalsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(a -> builder.addApprovals(toProto(a)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list approvals", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getApproval(GetApprovalRequest request, StreamObserver<com.deepcommerce.proto.approval.Approval> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.approval.Approval approval = approvalRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Approval not found: " + request.getId()));
            responseObserver.onNext(toProto(approval));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get approval {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getApprovalHistory(GetApprovalHistoryRequest request, StreamObserver<ListApprovalHistoryResponse> responseObserver) {
        try {
            List<com.deepcommerce.admindomain.domain.approval.ApprovalHistory> historyList = approvalHistoryRepository.findByApprovalId(request.getApprovalId());
            ListApprovalHistoryResponse.Builder builder = ListApprovalHistoryResponse.newBuilder();
            historyList.forEach(h -> builder.addHistory(toProtoHistory(h)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get approval history for {}", request.getApprovalId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    // The legacy wire contract carries caller-supplied status and identity only.
    // No write may reach persistence without a verified workspace and content binding.
    private static void denyWrite(StreamObserver<?> observer) {
        observer.onError(io.grpc.Status.PERMISSION_DENIED
                .withDescription("Verified approval workflow required").asRuntimeException());
    }

    @Override
    public void createApproval(CreateApprovalRequest request, StreamObserver<Approval> observer) {
        denyWrite(observer);
    }

    @Override
    public void updateApprovalStatus(UpdateApprovalStatusRequest request, StreamObserver<Approval> observer) {
        denyWrite(observer);
    }

    @Override
    public void approve(ApproveRequest request, StreamObserver<Approval> observer) {
        denyWrite(observer);
    }

    @Override
    public void reject(RejectRequest request, StreamObserver<Approval> observer) {
        denyWrite(observer);
    }

    private com.deepcommerce.proto.approval.Approval toProto(com.deepcommerce.admindomain.domain.approval.Approval a) {
        com.deepcommerce.proto.approval.Approval.Builder b = com.deepcommerce.proto.approval.Approval.newBuilder()
                .setId(a.getId() != null ? a.getId() : 0L)
                .setApprovalNo(a.getApprovalNo() != null ? a.getApprovalNo() : "")
                .setType(a.getType() != null ? a.getType() : "")
                .setTargetType(a.getTargetType() != null ? a.getTargetType() : "")
                .setTargetNo(a.getTargetNo() != null ? a.getTargetNo() : "")
                .setRequester(a.getRequester() != null ? a.getRequester() : "")
                .setStatus(a.getStatus() != null ? a.getStatus() : "");
        if (a.getApprover() != null) b.setApprover(a.getApprover());
        if (a.getRequestedAt() != null) b.setRequestedAt(a.getRequestedAt().toString());
        if (a.getApprovedAt() != null) b.setApprovedAt(a.getApprovedAt().toString());
        if (a.getComment() != null) b.setComment(a.getComment());
        if (a.getCreatedAt() != null) b.setCreatedAt(a.getCreatedAt().toString());
        if (a.getUpdatedAt() != null) b.setUpdatedAt(a.getUpdatedAt().toString());
        return b.build();
    }

    private com.deepcommerce.proto.approval.ApprovalHistory toProtoHistory(com.deepcommerce.admindomain.domain.approval.ApprovalHistory h) {
        com.deepcommerce.proto.approval.ApprovalHistory.Builder b = com.deepcommerce.proto.approval.ApprovalHistory.newBuilder()
                .setId(h.getId() != null ? h.getId() : 0L)
                .setApprovalId(h.getApprovalId() != null ? h.getApprovalId() : 0L)
                .setFromStatus(h.getFromStatus() != null ? h.getFromStatus() : "")
                .setToStatus(h.getToStatus() != null ? h.getToStatus() : "")
                .setOperator(h.getOperator() != null ? h.getOperator() : "");
        if (h.getOperatorRole() != null) b.setOperatorRole(h.getOperatorRole());
        if (h.getComment() != null) b.setComment(h.getComment());
        if (h.getCreatedAt() != null) b.setCreatedAt(h.getCreatedAt().toString());
        return b.build();
    }
}
