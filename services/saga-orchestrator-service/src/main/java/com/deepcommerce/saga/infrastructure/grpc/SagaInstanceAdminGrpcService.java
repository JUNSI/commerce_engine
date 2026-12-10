package com.deepcommerce.saga.infrastructure.grpc;

import com.deepcommerce.proto.saga.GetSagaInstanceByOrderNoRequest;
import com.deepcommerce.proto.saga.GetSagaInstanceRequest;
import com.deepcommerce.proto.saga.ListSagaInstancesRequest;
import com.deepcommerce.proto.saga.ListSagaInstancesResponse;
import com.deepcommerce.proto.saga.SagaDetail;
import com.deepcommerce.proto.saga.SagaInstanceAdminServiceGrpc;
import com.deepcommerce.proto.saga.SagaStepLog;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class SagaInstanceAdminGrpcService extends SagaInstanceAdminServiceGrpc.SagaInstanceAdminServiceImplBase {

    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepRepository sagaStepRepository;
    private final SagaDefinitionRepository sagaDefinitionRepository;

    @Override
    public void listSagaInstances(ListSagaInstancesRequest request,
                                  StreamObserver<ListSagaInstancesResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    request.getPage(),
                    request.getSize() > 0 ? request.getSize() : 20);

            Page<SagaInstance> page;
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                SagaInstance probe = new SagaInstance();
                probe.setStatus(request.getStatus());
                page = sagaInstanceRepository.findAll(Example.of(probe), pageable);
            } else {
                page = sagaInstanceRepository.findAll(pageable);
            }

            Map<String, String> typeToName = sagaDefinitionRepository.findByActiveTrue().stream()
                    .collect(Collectors.toMap(
                            SagaDefinitionEntity::getSagaType,
                            e -> e.getSagaName() != null ? e.getSagaName() : e.getSagaType(),
                            (a, b) -> a));

            ListSagaInstancesResponse.Builder builder = ListSagaInstancesResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());

            for (SagaInstance instance : page.getContent()) {
                String sagaName = typeToName.getOrDefault(instance.getSagaType(), instance.getSagaType());
                builder.addInstances(toProto(instance, sagaName, ""));
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list saga instances", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getSagaInstance(GetSagaInstanceRequest request,
                                StreamObserver<com.deepcommerce.proto.saga.SagaInstance> responseObserver) {
        try {
            SagaInstance instance = sagaInstanceRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga instance not found: " + request.getId()));

            String sagaName = resolveSagaName(instance.getSagaType());
            String currentStepName = resolveCurrentStepName(instance);

            responseObserver.onNext(toProto(instance, sagaName, currentStepName));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga instance {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getSagaInstanceByOrderNo(GetSagaInstanceByOrderNoRequest request,
                                         StreamObserver<ListSagaInstancesResponse> responseObserver) {
        try {
            Optional<SagaInstance> opt = sagaInstanceRepository.findBySagaKey(request.getOrderNo());
            List<SagaInstance> instances = opt.map(List::of).orElse(List.of());

            String sagaName = instances.isEmpty() ? "" : resolveSagaName(instances.get(0).getSagaType());

            ListSagaInstancesResponse.Builder builder = ListSagaInstancesResponse.newBuilder()
                    .setTotal(instances.size())
                    .setPage(0)
                    .setSize(instances.size());

            for (SagaInstance instance : instances) {
                builder.addInstances(toProto(instance, sagaName, ""));
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga instance by order no {}", request.getOrderNo(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getSagaInstanceDetail(GetSagaInstanceRequest request,
                                      StreamObserver<SagaDetail> responseObserver) {
        try {
            SagaInstance instance = sagaInstanceRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Saga instance not found: " + request.getId()));

            List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
            String sagaName = resolveSagaName(instance.getSagaType());
            String currentStepName = resolveCurrentStepName(instance);

            SagaDetail.Builder builder = SagaDetail.newBuilder()
                    .setSaga(toProto(instance, sagaName, currentStepName));

            for (SagaStep step : steps) {
                builder.addSteps(toStepLogProto(step));
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get saga instance detail {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private String resolveSagaName(String sagaType) {
        return sagaDefinitionRepository.findBySagaType(sagaType)
                .map(e -> e.getSagaName() != null ? e.getSagaName() : e.getSagaType())
                .orElse(sagaType);
    }

    private String resolveCurrentStepName(SagaInstance instance) {
        if (instance.getCurrentStep() == null || instance.getCurrentStep() < 0) {
            return "";
        }
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        int index = instance.getCurrentStep();
        if (index < steps.size()) {
            return steps.get(index).getStepName() != null ? steps.get(index).getStepName() : "";
        }
        return "";
    }

    private com.deepcommerce.proto.saga.SagaInstance toProto(SagaInstance instance, String sagaName,
                                                               String currentStepName) {
        com.deepcommerce.proto.saga.SagaInstance.Builder builder =
                com.deepcommerce.proto.saga.SagaInstance.newBuilder()
                        .setId(instance.getId() != null ? instance.getId() : 0L)
                        .setSagaType(instance.getSagaType() != null ? instance.getSagaType() : "")
                        .setSagaName(sagaName != null ? sagaName : "")
                        .setOrderNo(instance.getSagaKey() != null ? instance.getSagaKey() : "")
                        .setStatus(instance.getStatus() != null ? instance.getStatus() : "")
                        .setCurrentStep(currentStepName != null ? currentStepName : "")
                        .setCurrentStepIndex(instance.getCurrentStep() != null ? instance.getCurrentStep() : 0)
                        .setErrorMessage("")
                        .setOrchestratorSagaId(instance.getSagaKey() != null ? instance.getSagaKey() : "");

        if (instance.getCreatedAt() != null) {
            builder.setStartedAt(instance.getCreatedAt().toString());
        }
        if (instance.getCompletedAt() != null) {
            builder.setCompletedAt(instance.getCompletedAt().toString());
        }
        if (instance.getCreatedAt() != null) {
            builder.setCreatedAt(instance.getCreatedAt().toString());
        }
        if (instance.getUpdatedAt() != null) {
            builder.setUpdatedAt(instance.getUpdatedAt().toString());
        }

        return builder.build();
    }

    private SagaStepLog toStepLogProto(SagaStep step) {
        SagaStepLog.Builder builder = SagaStepLog.newBuilder()
                .setId(step.getId() != null ? step.getId() : 0L)
                .setSagaInstanceId(step.getSagaInstanceId() != null ? step.getSagaInstanceId() : 0L)
                .setStepName(step.getStepName() != null ? step.getStepName() : "")
                .setStepType(step.getActionType() != null ? step.getActionType() : "")
                .setStatus(step.getStatus() != null ? step.getStatus() : "")
                .setInputData(step.getInputSchema() != null ? step.getInputSchema() : "")
                .setOutputData(step.getOutputSchema() != null ? step.getOutputSchema() : "")
                .setErrorMessage(step.getErrorMsg() != null ? step.getErrorMsg() : "")
                .setSequence(step.getStepOrder() != null ? step.getStepOrder() : 0);

        if (step.getStartedAt() != null) {
            builder.setStartedAt(step.getStartedAt().toString());
        }
        if (step.getEndedAt() != null) {
            builder.setCompletedAt(step.getEndedAt().toString());
        }
        if (step.getCreatedAt() != null) {
            builder.setCreatedAt(step.getCreatedAt().toString());
        }

        return builder.build();
    }
}
