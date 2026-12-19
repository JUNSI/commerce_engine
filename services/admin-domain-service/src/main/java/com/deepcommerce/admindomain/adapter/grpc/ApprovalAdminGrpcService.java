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

import java.time.LocalDateTime;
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

    @Override
    public void createApproval(CreateApprovalRequest request, StreamObserver<com.deepcommerce.proto.approval.Approval> responseObserver) {
        if (request.getStatus() != null
            && ("APPROVED".equalsIgnoreCase(request.getStatus()) || "REJECTED".equalsIgnoreCase(request.getStatus()))) {
            responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                .withDescription("Approvals must start in a non-terminal status; use approve/reject with verified actor")
                .asRuntimeException());
            return;
        }
        try {
            com.deepcommerce.admindomain.domain.approval.Approval a = new com.deepcommerce.admindomain.domain.approval.Approval();
            a.setApprovalNo(request.getApprovalNo());
            a.setType(request.getType());
            a.setTargetType(request.getTargetType());
            a.setTargetNo(request.getTargetNo());
            a.setRequester(request.getRequester());
            a.setStatus(request.getStatus());
            a.setRequestedAt(LocalDateTime.now());
            com.deepcommerce.admindomain.domain.approval.Approval saved = approvalRepository.save(a);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create approval", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateApprovalStatus(UpdateApprovalStatusRequest request, StreamObserver<com.deepcommerce.proto.approval.Approval> responseObserver) {
        if (request.getStatus() != null
            && ("APPROVED".equalsIgnoreCase(request.getStatus()) || "REJECTED".equalsIgnoreCase(request.getStatus()))) {
            responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                .withDescription("Terminal approval status requires approve/reject with separation of duties")
                .asRuntimeException());
            return;
        }
        try {
            com.deepcommerce.admindomain.domain.approval.Approval a = approvalRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Approval not found: " + request.getId()));
            if ("APPROVED".equalsIgnoreCase(a.getStatus()) || "REJECTED".equalsIgnoreCase(a.getStatus())) {
                responseObserver.onError(io.grpc.Status.FAILED_PRECONDITION
                    .withDescription("Approval is already terminal").asRuntimeException());
                return;
            }
            String oldStatus = a.getStatus();
            a.setStatus(request.getStatus());
            if (request.getComment() != null && !request.getComment().isEmpty()) {
                a.setComment(request.getComment());
            }
            com.deepcommerce.admindomain.domain.approval.Approval saved = approvalRepository.save(a);
            com.deepcommerce.admindomain.domain.approval.ApprovalHistory history = new com.deepcommerce.admindomain.domain.approval.ApprovalHistory();
            history.setApprovalId(saved.getId());
            history.setFromStatus(oldStatus);
            history.setToStatus(saved.getStatus());
            history.setOperator("SYSTEM");
            history.setComment(request.getComment());
            approvalHistoryRepository.save(history);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update approval status {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void approve(ApproveRequest request, StreamObserver<com.deepcommerce.proto.approval.Approval> responseObserver) {
        if (request.getApprover() == null || request.getApprover().isBlank()) {
            responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                .withDescription("Verified approver identity is required").asRuntimeException());
            return;
        }
        try {
            com.deepcommerce.admindomain.domain.approval.Approval a = approvalRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Approval not found: " + request.getId()));
            if (request.getApprover().equalsIgnoreCase(a.getRequester())) {
                responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                    .withDescription("Separation of duties violation: requester cannot approve own approval")
                    .asRuntimeException());
                return;
            }
            if ("APPROVED".equalsIgnoreCase(a.getStatus()) || "REJECTED".equalsIgnoreCase(a.getStatus())) {
                responseObserver.onError(io.grpc.Status.FAILED_PRECONDITION
                    .withDescription("Approval is already terminal").asRuntimeException());
                return;
            }
            String oldStatus = a.getStatus();
            a.setStatus("APPROVED");
            a.setApprover(request.getApprover());
            a.setApprovedAt(LocalDateTime.now());
            if (request.getComment() != null && !request.getComment().isEmpty()) {
                a.setComment(request.getComment());
            }
            com.deepcommerce.admindomain.domain.approval.Approval saved = approvalRepository.save(a);
            com.deepcommerce.admindomain.domain.approval.ApprovalHistory history = new com.deepcommerce.admindomain.domain.approval.ApprovalHistory();
            history.setApprovalId(saved.getId());
            history.setFromStatus(oldStatus);
            history.setToStatus("APPROVED");
            history.setOperator(request.getApprover());
            history.setComment(request.getComment());
            approvalHistoryRepository.save(history);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to approve {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void reject(RejectRequest request, StreamObserver<com.deepcommerce.proto.approval.Approval> responseObserver) {
        if (request.getApprover() == null || request.getApprover().isBlank()) {
            responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                .withDescription("Verified reviewer identity is required").asRuntimeException());
            return;
        }
        try {
            com.deepcommerce.admindomain.domain.approval.Approval a = approvalRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Approval not found: " + request.getId()));
            if (request.getApprover().equalsIgnoreCase(a.getRequester())) {
                responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
                    .withDescription("Separation of duties violation: requester cannot reject own approval")
                    .asRuntimeException());
                return;
            }
            if ("APPROVED".equalsIgnoreCase(a.getStatus()) || "REJECTED".equalsIgnoreCase(a.getStatus())) {
                responseObserver.onError(io.grpc.Status.FAILED_PRECONDITION
                    .withDescription("Approval is already terminal").asRuntimeException());
                return;
            }
            String oldStatus = a.getStatus();
            a.setStatus("REJECTED");
            a.setApprover(request.getApprover());
            a.setApprovedAt(LocalDateTime.now());
            if (request.getComment() != null && !request.getComment().isEmpty()) {
                a.setComment(request.getComment());
            }
            com.deepcommerce.admindomain.domain.approval.Approval saved = approvalRepository.save(a);
            com.deepcommerce.admindomain.domain.approval.ApprovalHistory history = new com.deepcommerce.admindomain.domain.approval.ApprovalHistory();
            history.setApprovalId(saved.getId());
            history.setFromStatus(oldStatus);
            history.setToStatus("REJECTED");
            history.setOperator(request.getApprover());
            history.setComment(request.getComment());
            approvalHistoryRepository.save(history);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to reject {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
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
