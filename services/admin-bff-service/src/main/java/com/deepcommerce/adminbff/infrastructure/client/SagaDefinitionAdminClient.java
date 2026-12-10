package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.saga.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class SagaDefinitionAdminClient {

    @GrpcClient("saga-orchestrator-service")
    private SagaDefinitionAdminServiceGrpc.SagaDefinitionAdminServiceBlockingStub sagaDefinitionStub;

    public List<SagaDefinition> listSagaDefinitions(int page, int size, boolean active) {
        try {
            ListSagaDefinitionsRequest req = ListSagaDefinitionsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setActive(active)
                    .build();
            return sagaDefinitionStub.listSagaDefinitions(req).getDefinitionsList();
        } catch (Exception e) {
            log.warn("Failed to list saga definitions: {}", e.getMessage());
            return List.of();
        }
    }

    public SagaDefinition getSagaDefinition(Long id) {
        try {
            GetSagaDefinitionRequest req = GetSagaDefinitionRequest.newBuilder().setId(id).build();
            return sagaDefinitionStub.getSagaDefinition(req);
        } catch (Exception e) {
            log.warn("Failed to get saga definition: {}", e.getMessage());
            return null;
        }
    }

    public SagaDefinitionDetail getSagaDefinitionDetail(Long id) {
        try {
            GetSagaDefinitionRequest req = GetSagaDefinitionRequest.newBuilder().setId(id).build();
            return sagaDefinitionStub.getSagaDefinitionDetail(req);
        } catch (Exception e) {
            log.warn("Failed to get saga definition detail: {}", e.getMessage());
            return null;
        }
    }

    public SagaDefinition createSagaDefinition(CreateSagaDefinitionRequest req) {
        try {
            return sagaDefinitionStub.createSagaDefinition(req);
        } catch (Exception e) {
            log.warn("Failed to create saga definition: {}", e.getMessage());
            return null;
        }
    }

    public SagaDefinition updateSagaDefinition(UpdateSagaDefinitionRequest req) {
        try {
            return sagaDefinitionStub.updateSagaDefinition(req);
        } catch (Exception e) {
            log.warn("Failed to update saga definition: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteSagaDefinition(Long id) {
        try {
            DeleteSagaDefinitionRequest req = DeleteSagaDefinitionRequest.newBuilder().setId(id).build();
            return sagaDefinitionStub.deleteSagaDefinition(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete saga definition: {}", e.getMessage());
            return false;
        }
    }
}
