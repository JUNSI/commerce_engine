package com.deepcommerce.admindomain.adapter.grpc;


import com.deepcommerce.admindomain.domain.recon.ReconciliationRecordRepository;
import com.deepcommerce.proto.recon.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ReconciliationAdminGrpcService extends ReconciliationAdminServiceGrpc.ReconciliationAdminServiceImplBase {

    private final ReconciliationRecordRepository reconciliationRecordRepository;

    @Override
    public void listReconciliationRecords(ListReconciliationRecordsRequest request, StreamObserver<ListReconciliationRecordsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.admindomain.domain.recon.ReconciliationRecord> page;
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                page = reconciliationRecordRepository.findByStatus(request.getStatus(), pr);
            } else {
                page = reconciliationRecordRepository.findAll(pr);
            }
            ListReconciliationRecordsResponse.Builder builder = ListReconciliationRecordsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(r -> builder.addRecords(toProto(r)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list reconciliation records", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getReconciliationRecord(GetReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord record = reconciliationRecordRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ReconciliationRecord not found: " + request.getId()));
            responseObserver.onNext(toProto(record));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get reconciliation record {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createReconciliationRecord(CreateReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r = new com.deepcommerce.admindomain.domain.recon.ReconciliationRecord();
            r.setReconciliationNo(request.getReconciliationNo());
            r.setChannel(request.getChannel());
            r.setAdapterVendor(request.getAdapterVendor());
            r.setOrderNo(request.getOrderNo());
            r.setPaymentNo(request.getPaymentNo());
            if (request.getPlatformAmount() != null && !request.getPlatformAmount().isEmpty()) {
                r.setPlatformAmount(new BigDecimal(request.getPlatformAmount()));
            }
            if (request.getChannelAmount() != null && !request.getChannelAmount().isEmpty()) {
                r.setChannelAmount(new BigDecimal(request.getChannelAmount()));
            }
            if (request.getDiffAmount() != null && !request.getDiffAmount().isEmpty()) {
                r.setDiffAmount(new BigDecimal(request.getDiffAmount()));
            }
            r.setStatus(request.getStatus());
            r.setRemark(request.getRemark());
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord saved = reconciliationRecordRepository.save(r);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create reconciliation record", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateReconciliationRecord(UpdateReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r = reconciliationRecordRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ReconciliationRecord not found: " + request.getId()));
            if (request.getPlatformAmount() != null && !request.getPlatformAmount().isEmpty()) {
                r.setPlatformAmount(new BigDecimal(request.getPlatformAmount()));
            }
            if (request.getChannelAmount() != null && !request.getChannelAmount().isEmpty()) {
                r.setChannelAmount(new BigDecimal(request.getChannelAmount()));
            }
            if (request.getDiffAmount() != null && !request.getDiffAmount().isEmpty()) {
                r.setDiffAmount(new BigDecimal(request.getDiffAmount()));
            }
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                r.setStatus(request.getStatus());
            }
            if (request.getRemark() != null && !request.getRemark().isEmpty()) {
                r.setRemark(request.getRemark());
            }
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord saved = reconciliationRecordRepository.save(r);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update reconciliation record {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void confirmReconciliationRecord(ConfirmReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r = reconciliationRecordRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ReconciliationRecord not found: " + request.getId()));
            r.setStatus("CONFIRMED");
            r.setConfirmedBy(request.getConfirmedBy());
            r.setConfirmedAt(LocalDateTime.now());
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord saved = reconciliationRecordRepository.save(r);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to confirm reconciliation record {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void adjustReconciliationRecord(AdjustReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r = reconciliationRecordRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ReconciliationRecord not found: " + request.getId()));
            r.setStatus("ADJUSTED");
            r.setAdjustedBy(request.getAdjustedBy());
            r.setAdjustedAt(LocalDateTime.now());
            if (request.getRemark() != null && !request.getRemark().isEmpty()) {
                r.setRemark(request.getRemark());
            }
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord saved = reconciliationRecordRepository.save(r);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to adjust reconciliation record {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void closeReconciliationRecord(CloseReconciliationRecordRequest request, StreamObserver<com.deepcommerce.proto.recon.ReconciliationRecord> responseObserver) {
        try {
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r = reconciliationRecordRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ReconciliationRecord not found: " + request.getId()));
            r.setStatus("CLOSED");
            r.setClosedBy(request.getClosedBy());
            r.setClosedAt(LocalDateTime.now());
            if (request.getRemark() != null && !request.getRemark().isEmpty()) {
                r.setRemark(request.getRemark());
            }
            com.deepcommerce.admindomain.domain.recon.ReconciliationRecord saved = reconciliationRecordRepository.save(r);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to close reconciliation record {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.recon.ReconciliationRecord toProto(com.deepcommerce.admindomain.domain.recon.ReconciliationRecord r) {
        com.deepcommerce.proto.recon.ReconciliationRecord.Builder b = com.deepcommerce.proto.recon.ReconciliationRecord.newBuilder()
                .setId(r.getId() != null ? r.getId() : 0L)
                .setReconciliationNo(r.getReconciliationNo() != null ? r.getReconciliationNo() : "")
                .setStatus(r.getStatus() != null ? r.getStatus() : "");
        if (r.getChannel() != null) b.setChannel(r.getChannel());
        if (r.getAdapterVendor() != null) b.setAdapterVendor(r.getAdapterVendor());
        if (r.getOrderNo() != null) b.setOrderNo(r.getOrderNo());
        if (r.getPaymentNo() != null) b.setPaymentNo(r.getPaymentNo());
        if (r.getPlatformAmount() != null) b.setPlatformAmount(r.getPlatformAmount().toPlainString());
        if (r.getChannelAmount() != null) b.setChannelAmount(r.getChannelAmount().toPlainString());
        if (r.getDiffAmount() != null) b.setDiffAmount(r.getDiffAmount().toPlainString());
        if (r.getConfirmedBy() != null) b.setConfirmedBy(r.getConfirmedBy());
        if (r.getConfirmedAt() != null) b.setConfirmedAt(r.getConfirmedAt().toString());
        if (r.getAdjustedBy() != null) b.setAdjustedBy(r.getAdjustedBy());
        if (r.getAdjustedAt() != null) b.setAdjustedAt(r.getAdjustedAt().toString());
        if (r.getClosedBy() != null) b.setClosedBy(r.getClosedBy());
        if (r.getClosedAt() != null) b.setClosedAt(r.getClosedAt().toString());
        if (r.getRemark() != null) b.setRemark(r.getRemark());
        if (r.getCreatedAt() != null) b.setCreatedAt(r.getCreatedAt().toString());
        if (r.getUpdatedAt() != null) b.setUpdatedAt(r.getUpdatedAt().toString());
        return b.build();
    }
}
