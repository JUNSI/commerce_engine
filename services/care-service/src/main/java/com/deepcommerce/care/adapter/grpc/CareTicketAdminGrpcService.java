package com.deepcommerce.care.adapter.grpc;

import com.deepcommerce.care.application.service.CareTicketService;
import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.care.domain.entity.CareTicketComment;
import com.deepcommerce.care.domain.repository.CareTicketCommentRepository;
import com.deepcommerce.care.domain.repository.CareTicketRepository;
import com.deepcommerce.proto.care.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CareTicketAdminGrpcService extends CareTicketAdminServiceGrpc.CareTicketAdminServiceImplBase {

    private final CareTicketRepository careTicketRepository;
    private final CareTicketCommentRepository commentRepository;
    private final CareTicketService careTicketService;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_INSTANT;

    @Override
    public void listCareTickets(ListCareTicketsRequest request, StreamObserver<ListCareTicketsResponse> responseObserver) {
        try {
            Pageable pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<CareTicket> page;
            if (!request.getStatus().isEmpty()) {
                List<CareTicket> filtered = careTicketRepository.findByStatus(request.getStatus());
                page = toPage(filtered, pr);
            } else {
                page = careTicketRepository.findAll(pr);
            }
            // Apply search filter in memory if search is provided
            List<CareTicket> content = page.getContent();
            int total = (int) page.getTotalElements();
            if (!request.getSearch().isEmpty()) {
                String s = request.getSearch().toLowerCase();
                content = content.stream()
                        .filter(t -> (t.getOrderNo() != null && t.getOrderNo().toLowerCase().contains(s))
                                || (t.getTicketNo() != null && t.getTicketNo().toLowerCase().contains(s))
                                || (t.getSubject() != null && t.getSubject().toLowerCase().contains(s)))
                        .collect(Collectors.toList());
                total = content.size();
            }
            ListCareTicketsResponse.Builder builder = ListCareTicketsResponse.newBuilder()
                    .setTotal(total)
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            content.forEach(t -> builder.addTickets(toProto(t)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list care tickets", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getCareTicket(GetCareTicketRequest request, StreamObserver<com.deepcommerce.proto.care.CareTicket> responseObserver) {
        try {
            CareTicket ticket = careTicketRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Care ticket not found: " + request.getId()));
            responseObserver.onNext(toProto(ticket));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get care ticket", e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createCareTicket(CreateCareTicketRequest request, StreamObserver<com.deepcommerce.proto.care.CareTicket> responseObserver) {
        try {
            CareTicket ticket = new CareTicket();
            if (!request.getTicketNo().isEmpty()) {
                ticket.setTicketNo(request.getTicketNo());
            } else {
                ticket.setTicketNo("TKT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
            }
            if (!request.getOrderNo().isEmpty()) ticket.setOrderNo(request.getOrderNo());
            if (!request.getCustomerId().isEmpty()) ticket.setCustomerId(request.getCustomerId());
            if (!request.getType().isEmpty()) ticket.setType(request.getType());
            if (!request.getStatus().isEmpty()) {
                ticket.setStatus(request.getStatus());
            } else {
                ticket.setStatus("Open");
            }
            if (!request.getPriority().isEmpty()) ticket.setPriority(request.getPriority());
            if (!request.getSubject().isEmpty()) ticket.setSubject(request.getSubject());
            if (!request.getDescription().isEmpty()) ticket.setDescription(request.getDescription());
            if (!request.getAssignedTo().isEmpty()) ticket.setAssignedTo(request.getAssignedTo());
            CareTicket saved = careTicketRepository.save(ticket);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create care ticket", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateCareTicket(UpdateCareTicketRequest request, StreamObserver<com.deepcommerce.proto.care.CareTicket> responseObserver) {
        try {
            CareTicket ticket = careTicketRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Care ticket not found: " + request.getId()));
            if (!request.getTicketNo().isEmpty()) ticket.setTicketNo(request.getTicketNo());
            if (!request.getOrderNo().isEmpty()) ticket.setOrderNo(request.getOrderNo());
            if (!request.getCustomerId().isEmpty()) ticket.setCustomerId(request.getCustomerId());
            if (!request.getType().isEmpty()) ticket.setType(request.getType());
            if (!request.getStatus().isEmpty()) ticket.setStatus(request.getStatus());
            if (!request.getPriority().isEmpty()) ticket.setPriority(request.getPriority());
            if (!request.getSubject().isEmpty()) ticket.setSubject(request.getSubject());
            if (!request.getDescription().isEmpty()) ticket.setDescription(request.getDescription());
            if (!request.getAssignedTo().isEmpty()) ticket.setAssignedTo(request.getAssignedTo());
            CareTicket saved = careTicketRepository.save(ticket);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update care ticket", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateCareTicketStatus(UpdateCareTicketStatusRequest request, StreamObserver<com.deepcommerce.proto.care.CareTicket> responseObserver) {
        try {
            if (request.getStatus().isEmpty()) {
                throw new IllegalArgumentException("Status cannot be empty");
            }
            CareTicket update = new CareTicket();
            update.setStatus(request.getStatus());
            CareTicket saved = careTicketService.update(request.getId(), update);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update care ticket status", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void bulkUpdateCareTicketStatus(BulkUpdateCareTicketStatusRequest request, StreamObserver<BulkUpdateCareTicketStatusResponse> responseObserver) {
        try {
            if (request.getStatus().isEmpty()) {
                throw new IllegalArgumentException("Status cannot be empty");
            }
            BulkUpdateCareTicketStatusResponse.Builder builder = BulkUpdateCareTicketStatusResponse.newBuilder();
            for (long id : request.getIdsList()) {
                try {
                    CareTicket update = new CareTicket();
                    update.setStatus(request.getStatus());
                    CareTicket saved = careTicketService.update(id, update);
                    builder.addTickets(toProto(saved));
                } catch (Exception ex) {
                    log.error("Failed to update care ticket status for id={}", id, ex);
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to bulk update care ticket status", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.care.CareTicket toProto(CareTicket ticket) {
        com.deepcommerce.proto.care.CareTicket.Builder builder = com.deepcommerce.proto.care.CareTicket.newBuilder()
                .setId(ticket.getId() != null ? ticket.getId() : 0L)
                .setTicketNo(ticket.getTicketNo() == null ? "" : ticket.getTicketNo())
                .setOrderNo(ticket.getOrderNo() == null ? "" : ticket.getOrderNo())
                .setCustomerId(ticket.getCustomerId() == null ? "" : ticket.getCustomerId())
                .setType(ticket.getType() == null ? "" : ticket.getType())
                .setStatus(ticket.getStatus() == null ? "" : ticket.getStatus())
                .setPriority(ticket.getPriority() == null ? "" : ticket.getPriority())
                .setSubject(ticket.getSubject() == null ? "" : ticket.getSubject())
                .setDescription(ticket.getDescription() == null ? "" : ticket.getDescription())
                .setAssignedTo(ticket.getAssignedTo() == null ? "" : ticket.getAssignedTo())
                .setEvidenceUrls(ticket.getEvidenceUrls() == null ? "" : ticket.getEvidenceUrls())
                .setReturnReason(ticket.getReturnReason() == null ? "" : ticket.getReturnReason())
                .setRefundStatus(ticket.getRefundStatus() == null ? "" : ticket.getRefundStatus());
        if (ticket.getSyncState() != null) {
            builder.setSyncState(ticket.getSyncState());
        }
        if (ticket.getSyncDiffs() != null && !ticket.getSyncDiffs().isEmpty()) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                java.util.List<?> diffs = mapper.readValue(ticket.getSyncDiffs(), java.util.List.class);
                for (Object d : diffs) {
                    if (d instanceof java.util.Map) {
                        java.util.Map<String, Object> m = (java.util.Map<String, Object>) d;
                        com.deepcommerce.proto.care.SyncDiff.Builder diffBuilder = com.deepcommerce.proto.care.SyncDiff.newBuilder()
                                .setField(String.valueOf(m.getOrDefault("field", "")))
                                .setCrmValue(String.valueOf(m.getOrDefault("crmValue", "")))
                                .setCeValue(String.valueOf(m.getOrDefault("ceValue", "")))
                                .setSeverity(String.valueOf(m.getOrDefault("severity", "")));
                        builder.addSyncDiffs(diffBuilder);
                    }
                }
            } catch (Exception e) {
                log.warn("Failed to parse sync_diffs for ticket {}", ticket.getId(), e);
            }
        }
        if (ticket.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(ticket.getCreatedAt()));
        }
        if (ticket.getUpdatedAt() != null) {
            builder.setUpdatedAt(DTF.format(ticket.getUpdatedAt()));
        }
        return builder.build();
    }

    @Override
    public void listCareTicketComments(ListCareTicketCommentsRequest request, StreamObserver<ListCareTicketCommentsResponse> responseObserver) {
        try {
            List<CareTicketComment> comments = commentRepository.findByTicketIdOrderByCreatedAtDesc(request.getTicketId());
            ListCareTicketCommentsResponse.Builder builder = ListCareTicketCommentsResponse.newBuilder();
            comments.forEach(c -> builder.addComments(commentToProto(c)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list care ticket comments", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void addCareTicketComment(AddCareTicketCommentRequest request, StreamObserver<com.deepcommerce.proto.care.CareTicketComment> responseObserver) {
        try {
            CareTicketComment comment = new CareTicketComment();
            comment.setTicketId(request.getTicketId());
            comment.setAuthor(request.getAuthor());
            comment.setContent(request.getContent());
            CareTicketComment saved = commentRepository.save(comment);
            responseObserver.onNext(commentToProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to add care ticket comment", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.care.CareTicketComment commentToProto(CareTicketComment comment) {
        com.deepcommerce.proto.care.CareTicketComment.Builder builder = com.deepcommerce.proto.care.CareTicketComment.newBuilder()
                .setId(comment.getId() != null ? comment.getId() : 0L)
                .setTicketId(comment.getTicketId() != null ? comment.getTicketId() : 0L)
                .setAuthor(comment.getAuthor() == null ? "" : comment.getAuthor())
                .setContent(comment.getContent() == null ? "" : comment.getContent());
        if (comment.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(comment.getCreatedAt()));
        }
        return builder.build();
    }

    private <T> Page<T> toPage(List<T> list, Pageable pageable) {
        int total = list.size();
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), total);
        List<T> content = start >= total ? List.of() : list.subList(start, end);
        return new PageImpl<>(content, pageable, total);
    }
}
