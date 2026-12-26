package com.deepcommerce.configuration.adapter.grpc;

import com.deepcommerce.configuration.domain.repository.FeatureFlagRepository;
import com.deepcommerce.proto.configuration.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@Slf4j
@GrpcService
@Profile("legacy-config")
@RequiredArgsConstructor
public class FeatureFlagAdminGrpcService extends FeatureFlagAdminServiceGrpc.FeatureFlagAdminServiceImplBase {

    private final FeatureFlagRepository featureFlagRepository;

    @Override
    public void listFeatureFlags(ListFeatureFlagsRequest request, StreamObserver<ListFeatureFlagsResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.configuration.domain.entity.FeatureFlag> page;
            if (request.getEnabled()) {
                com.deepcommerce.configuration.domain.entity.FeatureFlag probe = new com.deepcommerce.configuration.domain.entity.FeatureFlag();
                probe.setEnabled(true);
                page = featureFlagRepository.findAll(Example.of(probe), pr);
            } else {
                page = featureFlagRepository.findAll(pr);
            }
            ListFeatureFlagsResponse.Builder builder = ListFeatureFlagsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(f -> builder.addFlags(toProto(f)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list feature flags", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getFeatureFlag(GetFeatureFlagRequest request, StreamObserver<com.deepcommerce.proto.configuration.FeatureFlag> responseObserver) {
        try {
            com.deepcommerce.configuration.domain.entity.FeatureFlag flag = featureFlagRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("FeatureFlag not found: " + request.getId()));
            responseObserver.onNext(toProto(flag));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get feature flag {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createFeatureFlag(CreateFeatureFlagRequest request, StreamObserver<com.deepcommerce.proto.configuration.FeatureFlag> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy feature-flag gRPC write is retired; use governed feature changes").asRuntimeException());
        return;
        /* retired
        try {
            com.deepcommerce.configuration.domain.entity.FeatureFlag flag = new com.deepcommerce.configuration.domain.entity.FeatureFlag();
            flag.setFlagKey(request.getFlagKey());
            flag.setName(request.getName());
            flag.setEnabled(request.getEnabled());
            flag.setGrayScalePercent(request.getGrayScalePercent());
            flag.setWhiteList(request.getWhiteList());
            flag.setDescription(request.getDescription());
            com.deepcommerce.configuration.domain.entity.FeatureFlag saved = featureFlagRepository.save(flag);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create feature flag", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    @Override
    public void updateFeatureFlag(UpdateFeatureFlagRequest request, StreamObserver<com.deepcommerce.proto.configuration.FeatureFlag> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy feature-flag gRPC write is retired; use governed feature changes").asRuntimeException());
        return;
        /* retired
        try {
            com.deepcommerce.configuration.domain.entity.FeatureFlag flag = featureFlagRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("FeatureFlag not found: " + request.getId()));
            if (request.getFlagKey() != null && !request.getFlagKey().isEmpty()) {
                flag.setFlagKey(request.getFlagKey());
            }
            if (request.getName() != null && !request.getName().isEmpty()) {
                flag.setName(request.getName());
            }
            flag.setEnabled(request.getEnabled());
            flag.setGrayScalePercent(request.getGrayScalePercent());
            if (request.getWhiteList() != null && !request.getWhiteList().isEmpty()) {
                flag.setWhiteList(request.getWhiteList());
            }
            if (request.getDescription() != null && !request.getDescription().isEmpty()) {
                flag.setDescription(request.getDescription());
            }
            com.deepcommerce.configuration.domain.entity.FeatureFlag saved = featureFlagRepository.save(flag);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update feature flag {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    @Override
    public void deleteFeatureFlag(DeleteFeatureFlagRequest request, StreamObserver<DeleteFeatureFlagResponse> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy feature-flag gRPC write is retired; use governed feature changes").asRuntimeException());
        return;
        /* retired
        try {
            featureFlagRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteFeatureFlagResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete feature flag {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    private com.deepcommerce.proto.configuration.FeatureFlag toProto(com.deepcommerce.configuration.domain.entity.FeatureFlag f) {
        com.deepcommerce.proto.configuration.FeatureFlag.Builder b = com.deepcommerce.proto.configuration.FeatureFlag.newBuilder()
                .setId(f.getId())
                .setFlagKey(f.getFlagKey() != null ? f.getFlagKey() : "")
                .setName(f.getName() != null ? f.getName() : "")
                .setEnabled(f.isEnabled())
                .setGrayScalePercent(f.getGrayScalePercent() != null ? f.getGrayScalePercent() : 0)
                .setWhiteList(f.getWhiteList() != null ? f.getWhiteList() : "")
                .setDescription(f.getDescription() != null ? f.getDescription() : "");
        if (f.getCreatedAt() != null) b.setCreatedAt(f.getCreatedAt().toString());
        if (f.getUpdatedAt() != null) b.setUpdatedAt(f.getUpdatedAt().toString());
        return b.build();
    }
}
