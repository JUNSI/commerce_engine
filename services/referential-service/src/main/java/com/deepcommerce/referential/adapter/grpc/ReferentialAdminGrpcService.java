package com.deepcommerce.referential.adapter.grpc;

import com.deepcommerce.proto.referential.*;
import com.deepcommerce.referential.domain.entity.ReferentialEntry;
import com.deepcommerce.referential.domain.repository.ReferentialEntryRepository;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ReferentialAdminGrpcService extends ReferentialAdminServiceGrpc.ReferentialAdminServiceImplBase {

    private final ReferentialEntryRepository referentialEntryRepository;

    @Override
    public void listReferentials(ListReferentialsRequest request, StreamObserver<ListReferentialsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<ReferentialEntry> page;
            if (request.getCategory() != null && !request.getCategory().isEmpty()) {
                ReferentialEntry probe = new ReferentialEntry();
                probe.setCategory(request.getCategory());
                page = referentialEntryRepository.findAll(Example.of(probe), pr);
            } else {
                page = referentialEntryRepository.findAll(pr);
            }
            ListReferentialsResponse.Builder builder = ListReferentialsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(r -> builder.addReferentials(toProto(r)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list referentials", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getReferential(GetReferentialRequest request, StreamObserver<Referential> responseObserver) {
        try {
            ReferentialEntry entry = referentialEntryRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Referential not found: " + request.getId()));
            responseObserver.onNext(toProto(entry));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get referential {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createReferential(CreateReferentialRequest request, StreamObserver<Referential> responseObserver) {
        try {
            ReferentialEntry entry = new ReferentialEntry();
            entry.setCategory(request.getCategory());
            entry.setCode(request.getCode());
            entry.setValue(request.getValue());
            entry.setLocale(request.getLocale());
            entry.setSortOrder(request.getSortOrder());
            entry.setActive(request.getActive());
            ReferentialEntry saved = referentialEntryRepository.save(entry);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create referential", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateReferential(UpdateReferentialRequest request, StreamObserver<Referential> responseObserver) {
        try {
            ReferentialEntry entry = referentialEntryRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Referential not found: " + request.getId()));
            if (request.getCategory() != null && !request.getCategory().isEmpty()) {
                entry.setCategory(request.getCategory());
            }
            if (request.getCode() != null && !request.getCode().isEmpty()) {
                entry.setCode(request.getCode());
            }
            if (request.getValue() != null && !request.getValue().isEmpty()) {
                entry.setValue(request.getValue());
            }
            if (request.getLocale() != null && !request.getLocale().isEmpty()) {
                entry.setLocale(request.getLocale());
            }
            entry.setSortOrder(request.getSortOrder());
            entry.setActive(request.getActive());
            ReferentialEntry saved = referentialEntryRepository.save(entry);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update referential {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteReferential(DeleteReferentialRequest request, StreamObserver<DeleteReferentialResponse> responseObserver) {
        try {
            referentialEntryRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteReferentialResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete referential {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private Referential toProto(ReferentialEntry r) {
        Referential.Builder b = Referential.newBuilder()
                .setId(r.getId())
                .setCategory(r.getCategory() != null ? r.getCategory() : "")
                .setCode(r.getCode() != null ? r.getCode() : "")
                .setValue(r.getValue() != null ? r.getValue() : "")
                .setLocale(r.getLocale() != null ? r.getLocale() : "")
                .setSortOrder(r.getSortOrder() != null ? r.getSortOrder() : 0)
                .setActive(r.isActive());
        if (r.getCreatedAt() != null) b.setCreatedAt(r.getCreatedAt().toString());
        if (r.getUpdatedAt() != null) b.setUpdatedAt(r.getUpdatedAt().toString());
        return b.build();
    }
}
