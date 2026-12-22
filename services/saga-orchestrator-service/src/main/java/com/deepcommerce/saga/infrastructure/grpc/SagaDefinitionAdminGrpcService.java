package com.deepcommerce.saga.infrastructure.grpc;

import com.deepcommerce.proto.saga.CreateSagaDefinitionRequest;
import com.deepcommerce.proto.saga.DeleteSagaDefinitionRequest;
import com.deepcommerce.proto.saga.DeleteSagaDefinitionResponse;
import com.deepcommerce.proto.saga.GetSagaDefinitionRequest;
import com.deepcommerce.proto.saga.ListSagaDefinitionsRequest;
import com.deepcommerce.proto.saga.ListSagaDefinitionsResponse;
import com.deepcommerce.proto.saga.SagaDefinition;
import com.deepcommerce.proto.saga.SagaDefinitionAdminServiceGrpc;
import com.deepcommerce.proto.saga.SagaDefinitionDetail;
import com.deepcommerce.proto.saga.UpdateSagaDefinitionRequest;
import com.deepcommerce.saga.application.SagaApiException;
import com.deepcommerce.saga.application.SagaDefinitionGovernanceService;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.SagaDefinitionVersion;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.deepcommerce.saga.domain.repository.SagaDefinitionVersionRepository;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * gRPC admin facade over the versioned Saga governance service. Mutations create DRAFT
 * versions only; they never overwrite the live runtime registry or activate definitions.
 */
@Slf4j
@GrpcService(interceptors = {SagaGrpcAuthInterceptor.class})
@RequiredArgsConstructor
public class SagaDefinitionAdminGrpcService extends SagaDefinitionAdminServiceGrpc.SagaDefinitionAdminServiceImplBase {


    private final SagaDefinitionRepository sagaDefinitionRepository;
    private final SagaDefinitionVersionRepository versionRepository;
    private final SagaDefinitionGovernanceService governanceService;

    @Override
    public void listSagaDefinitions(ListSagaDefinitionsRequest request,
                                    StreamObserver<ListSagaDefinitionsResponse> responseObserver) {
        try {
            List<Map<String, Object>> all = governanceService.listDefinitions();
            boolean activeOnly = request.getActive();
            if (activeOnly) {
                all = all.stream().filter(m -> Boolean.TRUE.equals(m.get("active"))).toList();
            }
            int page = Math.max(request.getPage(), 0);
            int size = request.getSize() > 0 ? request.getSize() : 20;
            int from = Math.min(page * size, all.size());
            int to = Math.min(from + size, all.size());
            List<Map<String, Object>> slice = all.subList(from, to);

            ListSagaDefinitionsResponse.Builder builder = ListSagaDefinitionsResponse.newBuilder()
                    .setTotal(all.size())
                    .setPage(page)
                    .setSize(size);
            for (Map<String, Object> item : slice) {
                builder.addDefinitions(toProto(item));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list saga definitions", e);
            responseObserver.onError(mapStatus(e));
        }
    }

    @Override
    public void getSagaDefinition(GetSagaDefinitionRequest request,
                                  StreamObserver<SagaDefinition> responseObserver) {
        try {
            Map<String, Object> definition = findDefinitionById(request.getId());
            responseObserver.onNext(toProto(definition));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga definition {}", request.getId(), e);
            responseObserver.onError(mapStatus(e));
        }
    }

    @Override
    public void getSagaDefinitionDetail(GetSagaDefinitionRequest request,
                                        StreamObserver<SagaDefinitionDetail> responseObserver) {
        try {
            Map<String, Object> definition = findDefinitionById(request.getId());
            String yamlContent = definition.get("yamlContent") != null ? String.valueOf(definition.get("yamlContent")) : "";
            String triggerEvents = definition.get("triggerEvents") != null ? String.valueOf(definition.get("triggerEvents")) : "";
            String keyField = definition.get("keyField") != null ? String.valueOf(definition.get("keyField")) : "";
            SagaDefinitionDetail.Builder builder = SagaDefinitionDetail.newBuilder()
                    .setId(longValue(definition.get("id")))
                    .setSagaType(stringValue(definition.get("sagaType")))
                    .setSagaName(stringValue(definition.get("sagaName")))
                    .setYamlContent(yamlContent)
                    .setTriggerEvents(triggerEvents)
                    .setKeyField(keyField)
                    .setDescription(stringValue(definition.get("description")))
                    .setVersion(intValue(definition.get("version")))
                    .setActive(Boolean.TRUE.equals(definition.get("active")))
                    .setCreatedAt(stringValue(definition.get("createdAt")))
                    .setUpdatedAt(stringValue(definition.get("updatedAt")));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga definition detail {}", request.getId(), e);
            responseObserver.onError(mapStatus(e));
        }
    }

    @Override
    public void createSagaDefinition(CreateSagaDefinitionRequest request,
                                     StreamObserver<SagaDefinition> responseObserver) {
        try {
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (!request.getSagaName().isBlank()) metadata.put("name", request.getSagaName());
            if (!request.getTriggerEvents().isBlank()) metadata.put("trigger", request.getTriggerEvents());
            if (!request.getKeyField().isBlank()) metadata.put("key", request.getKeyField());
            if (!request.getDescription().isBlank()) metadata.put("description", request.getDescription());
            Map<String, Object> saved = governanceService.saveDraft(
                request.getSagaType(), request.getYamlContent(), metadata, requireActor());
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create saga definition draft", e);
            responseObserver.onError(mapStatus(e));
        }
    }

    @Override
    public void updateSagaDefinition(UpdateSagaDefinitionRequest request,
                                     StreamObserver<SagaDefinition> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> SagaApiException.notFound("Saga definition not found: " + request.getId()));
            String type = request.getSagaType().isBlank() ? entity.getSagaType() : request.getSagaType();
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (!request.getSagaName().isBlank()) metadata.put("name", request.getSagaName());
            if (!request.getTriggerEvents().isBlank()) metadata.put("trigger", request.getTriggerEvents());
            if (!request.getKeyField().isBlank()) metadata.put("key", request.getKeyField());
            if (!request.getDescription().isBlank()) metadata.put("description", request.getDescription());
            Map<String, Object> saved = governanceService.saveDraft(
                type, request.getYamlContent(), metadata, requireActor());
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update saga definition draft {}", request.getId(), e);
            responseObserver.onError(mapStatus(e));
        }
    }

    @Override
    public void deleteSagaDefinition(DeleteSagaDefinitionRequest request,
                                     StreamObserver<DeleteSagaDefinitionResponse> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> SagaApiException.notFound("Saga definition not found: " + request.getId()));
            governanceService.deactivate(entity.getSagaType(), requireActor());
            responseObserver.onNext(DeleteSagaDefinitionResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to deactivate saga definition {}", request.getId(), e);
            responseObserver.onError(mapStatus(e));
        }
    }

    private String requireActor() {
        String actor = SagaGrpcAuthInterceptor.ACTOR_KEY.get();
        if (actor == null || actor.isBlank()) {
            throw SagaApiException.unauthorized("Authenticated operator identity is required for Saga definition admin gRPC");
        }
        return actor.trim();
    }

    private Map<String, Object> findDefinitionById(Long id) {
        var entity = sagaDefinitionRepository.findById(id);
        if (entity.isPresent()) {
            return governanceService.getDefinition(entity.get().getSagaType());
        }
        SagaDefinitionVersion version = versionRepository.findById(id)
                .orElseThrow(() -> SagaApiException.notFound("Saga definition not found: " + id));
        return governanceService.getDefinition(version.getSagaType());
    }

    private SagaDefinition toProto(Map<String, Object> definition) {
        return SagaDefinition.newBuilder()
                .setId(longValue(definition.get("id")))
                .setSagaType(stringValue(definition.get("sagaType")))
                .setSagaName(stringValue(definition.get("sagaName")))
                .setDescription(stringValue(definition.get("description")))
                .setVersion(intValue(definition.get("version")))
                .setActive(Boolean.TRUE.equals(definition.get("active")))
                .setCreatedAt(stringValue(definition.get("createdAt")))
                .setUpdatedAt(stringValue(definition.get("updatedAt")))
                .build();
    }

    private io.grpc.StatusRuntimeException mapStatus(Exception e) {
        if (e instanceof SagaApiException api) {
            return switch (api.getStatus()) {
                case NOT_FOUND -> io.grpc.Status.NOT_FOUND.withDescription(api.getMessage()).asRuntimeException();
                case FORBIDDEN, UNAUTHORIZED -> io.grpc.Status.PERMISSION_DENIED
                    .withDescription(api.getMessage()).asRuntimeException();
                case CONFLICT -> io.grpc.Status.FAILED_PRECONDITION
                    .withDescription(api.getMessage()).asRuntimeException();
                default -> io.grpc.Status.INVALID_ARGUMENT.withDescription(api.getMessage()).asRuntimeException();
            };
        }
        if (e instanceof IllegalArgumentException) {
            return io.grpc.Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
        }
        return io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException();
    }

    private long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text) {
            try { return Long.parseLong(text); } catch (NumberFormatException ignored) { return 0L; }
        }
        return 0L;
    }

    private int intValue(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String text) {
            try { return Integer.parseInt(text); } catch (NumberFormatException ignored) { return 0; }
        }
        return 0;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
