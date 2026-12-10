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
import com.deepcommerce.saga.application.SagaDefinitionRegistry;
import com.deepcommerce.saga.application.YamlSagaDefinition;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class SagaDefinitionAdminGrpcService extends SagaDefinitionAdminServiceGrpc.SagaDefinitionAdminServiceImplBase {

    private final SagaDefinitionRepository sagaDefinitionRepository;
    private final SagaDefinitionRegistry sagaDefinitionRegistry;
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    @Override
    public void listSagaDefinitions(ListSagaDefinitionsRequest request,
                                    StreamObserver<ListSagaDefinitionsResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    request.getPage(),
                    request.getSize() > 0 ? request.getSize() : 20);

            Page<SagaDefinitionEntity> page;
            if (request.getActive()) {
                SagaDefinitionEntity probe = new SagaDefinitionEntity();
                probe.setActive(true);
                page = sagaDefinitionRepository.findAll(Example.of(probe), pageable);
            } else {
                page = sagaDefinitionRepository.findAll(pageable);
            }

            ListSagaDefinitionsResponse.Builder builder = ListSagaDefinitionsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());

            for (SagaDefinitionEntity entity : page.getContent()) {
                builder.addDefinitions(toProto(entity));
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list saga definitions", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getSagaDefinition(GetSagaDefinitionRequest request,
                                  StreamObserver<SagaDefinition> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga definition not found: " + request.getId()));

            responseObserver.onNext(toProto(entity));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga definition {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getSagaDefinitionDetail(GetSagaDefinitionRequest request,
                                        StreamObserver<SagaDefinitionDetail> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga definition not found: " + request.getId()));

            responseObserver.onNext(toDetailProto(entity));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga definition detail {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createSagaDefinition(CreateSagaDefinitionRequest request,
                                     StreamObserver<SagaDefinition> responseObserver) {
        try {
            YamlSagaDefinition def = yamlMapper.readValue(request.getYamlContent(), YamlSagaDefinition.class);
            if (def.getType() == null || def.getType().isBlank()) {
                throw new IllegalArgumentException("Saga type must not be empty");
            }

            if (sagaDefinitionRepository.existsBySagaType(request.getSagaType())) {
                throw new IllegalArgumentException("Saga definition already exists: " + request.getSagaType());
            }

            SagaDefinitionEntity entity = new SagaDefinitionEntity();
            entity.setSagaType(request.getSagaType());
            entity.setSagaName(request.getSagaName());
            entity.setDescription(request.getDescription());
            entity.setYamlContent(request.getYamlContent());
            entity.setActive(request.getActive());
            entity.setVersion(1);
            entity.setCreatedBy("grpc-admin");

            SagaDefinitionEntity saved = sagaDefinitionRepository.save(entity);

            sagaDefinitionRegistry.register(def);

            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create saga definition", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateSagaDefinition(UpdateSagaDefinitionRequest request,
                                     StreamObserver<SagaDefinition> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga definition not found: " + request.getId()));

            YamlSagaDefinition def = yamlMapper.readValue(request.getYamlContent(), YamlSagaDefinition.class);
            if (def.getType() == null || def.getType().isBlank()) {
                throw new IllegalArgumentException("Saga type must not be empty");
            }

            entity.setSagaType(request.getSagaType());
            entity.setSagaName(request.getSagaName());
            entity.setDescription(request.getDescription());
            entity.setYamlContent(request.getYamlContent());
            entity.setActive(request.getActive());
            entity.setVersion((entity.getVersion() != null ? entity.getVersion() : 1) + 1);
            entity.setUpdatedBy("grpc-admin");

            SagaDefinitionEntity saved = sagaDefinitionRepository.save(entity);

            sagaDefinitionRegistry.register(def);

            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update saga definition {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteSagaDefinition(DeleteSagaDefinitionRequest request,
                                     StreamObserver<DeleteSagaDefinitionResponse> responseObserver) {
        try {
            SagaDefinitionEntity entity = sagaDefinitionRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga definition not found: " + request.getId()));

            entity.setActive(false);
            entity.setUpdatedBy("grpc-admin");
            sagaDefinitionRepository.save(entity);

            sagaDefinitionRegistry.unregister(entity.getSagaType());

            responseObserver.onNext(DeleteSagaDefinitionResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete saga definition {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private SagaDefinition toProto(SagaDefinitionEntity entity) {
        SagaDefinition.Builder builder = SagaDefinition.newBuilder()
                .setId(entity.getId() != null ? entity.getId() : 0L)
                .setSagaType(entity.getSagaType() != null ? entity.getSagaType() : "")
                .setSagaName(entity.getSagaName() != null ? entity.getSagaName() : "")
                .setDescription(entity.getDescription() != null ? entity.getDescription() : "")
                .setVersion(entity.getVersion() != null ? entity.getVersion() : 0)
                .setActive(entity.getActive() != null ? entity.getActive() : false);

        if (entity.getCreatedAt() != null) {
            builder.setCreatedAt(entity.getCreatedAt().toString());
        }
        if (entity.getUpdatedAt() != null) {
            builder.setUpdatedAt(entity.getUpdatedAt().toString());
        }

        return builder.build();
    }

    private SagaDefinitionDetail toDetailProto(SagaDefinitionEntity entity) {
        String triggerEvents = extractYamlField(entity.getYamlContent(), "trigger");
        String keyField = extractYamlField(entity.getYamlContent(), "key");

        SagaDefinitionDetail.Builder builder = SagaDefinitionDetail.newBuilder()
                .setId(entity.getId() != null ? entity.getId() : 0L)
                .setSagaType(entity.getSagaType() != null ? entity.getSagaType() : "")
                .setSagaName(entity.getSagaName() != null ? entity.getSagaName() : "")
                .setYamlContent(entity.getYamlContent() != null ? entity.getYamlContent() : "")
                .setTriggerEvents(triggerEvents != null ? triggerEvents : "")
                .setKeyField(keyField != null ? keyField : "")
                .setDescription(entity.getDescription() != null ? entity.getDescription() : "")
                .setVersion(entity.getVersion() != null ? entity.getVersion() : 0)
                .setActive(entity.getActive() != null ? entity.getActive() : false);

        if (entity.getCreatedAt() != null) {
            builder.setCreatedAt(entity.getCreatedAt().toString());
        }
        if (entity.getUpdatedAt() != null) {
            builder.setUpdatedAt(entity.getUpdatedAt().toString());
        }

        return builder.build();
    }

    private String extractYamlField(String yamlContent, String fieldName) {
        try {
            JsonNode root = yamlMapper.readTree(yamlContent);
            JsonNode node = root.get(fieldName);
            if (node == null || node.isNull()) {
                return "";
            }
            if (node.isArray()) {
                List<String> values = new ArrayList<>();
                node.forEach(n -> {
                    if (n != null && !n.isNull()) {
                        values.add(n.asText(""));
                    }
                });
                return String.join(",", values);
            }
            return node.asText("");
        } catch (Exception e) {
            return "";
        }
    }
}
