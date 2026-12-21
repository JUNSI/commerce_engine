package com.deepcommerce.configuration.adapter.grpc;

import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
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
public class ConfigEntryAdminGrpcService extends ConfigEntryAdminServiceGrpc.ConfigEntryAdminServiceImplBase {

    private final ConfigEntryRepository configEntryRepository;

    @Override
    public void listConfigEntries(ListConfigEntriesRequest request, StreamObserver<ListConfigEntriesResponse> responseObserver) {
        try {
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<com.deepcommerce.configuration.domain.entity.ConfigEntry> page;
            if (request.getScope() != null && !request.getScope().isEmpty()) {
                com.deepcommerce.configuration.domain.entity.ConfigEntry probe = new com.deepcommerce.configuration.domain.entity.ConfigEntry();
                probe.setScope(request.getScope());
                page = configEntryRepository.findAll(Example.of(probe), pr);
            } else {
                page = configEntryRepository.findAll(pr);
            }
            ListConfigEntriesResponse.Builder builder = ListConfigEntriesResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(e -> builder.addEntries(toProto(e)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list config entries", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getConfigEntry(GetConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        try {
            com.deepcommerce.configuration.domain.entity.ConfigEntry entry = configEntryRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ConfigEntry not found: " + request.getId()));
            responseObserver.onNext(toProto(entry));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get config entry {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createConfigEntry(CreateConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy config-entry gRPC write is retired; use governed config API").asRuntimeException());
        return;
        /* retired
        try {
            com.deepcommerce.configuration.domain.entity.ConfigEntry entry = new com.deepcommerce.configuration.domain.entity.ConfigEntry();
            entry.setConfigKey(request.getConfigKey());
            entry.setConfigValue(request.getConfigValue());
            entry.setScope(request.getScope());
            entry.setDescription(request.getDescription());
            com.deepcommerce.configuration.domain.entity.ConfigEntry saved = configEntryRepository.save(entry);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create config entry", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    @Override
    public void updateConfigEntry(UpdateConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy config-entry gRPC write is retired; use governed config API").asRuntimeException());
        return;
        /* retired
        try {
            com.deepcommerce.configuration.domain.entity.ConfigEntry entry = configEntryRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("ConfigEntry not found: " + request.getId()));
            if (request.getConfigKey() != null && !request.getConfigKey().isEmpty()) {
                entry.setConfigKey(request.getConfigKey());
            }
            if (request.getConfigValue() != null && !request.getConfigValue().isEmpty()) {
                entry.setConfigValue(request.getConfigValue());
            }
            if (request.getScope() != null && !request.getScope().isEmpty()) {
                entry.setScope(request.getScope());
            }
            if (request.getDescription() != null && !request.getDescription().isEmpty()) {
                entry.setDescription(request.getDescription());
            }
            com.deepcommerce.configuration.domain.entity.ConfigEntry saved = configEntryRepository.save(entry);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update config entry {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    @Override
    public void deleteConfigEntry(DeleteConfigEntryRequest request, StreamObserver<DeleteConfigEntryResponse> responseObserver) {
        responseObserver.onError(io.grpc.Status.PERMISSION_DENIED
            .withDescription("Legacy config-entry gRPC write is retired; use governed config API").asRuntimeException());
        return;
        /* retired
        try {
            configEntryRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteConfigEntryResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete config entry {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
        */
    }

    private com.deepcommerce.proto.configuration.ConfigEntry toProto(com.deepcommerce.configuration.domain.entity.ConfigEntry e) {
        com.deepcommerce.proto.configuration.ConfigEntry.Builder b = com.deepcommerce.proto.configuration.ConfigEntry.newBuilder()
                .setId(e.getId())
                .setConfigKey(e.getConfigKey() != null ? e.getConfigKey() : "")
                .setConfigValue(e.getConfigValue() != null ? e.getConfigValue() : "")
                .setScope(e.getScope() != null ? e.getScope() : "")
                .setDescription(e.getDescription() != null ? e.getDescription() : "")
                .setVersion(e.getVersion() != null ? e.getVersion().intValue() : 0);
        if (e.getCreatedAt() != null) b.setCreatedAt(e.getCreatedAt().toString());
        if (e.getUpdatedAt() != null) b.setUpdatedAt(e.getUpdatedAt().toString());
        return b.build();
    }
}
