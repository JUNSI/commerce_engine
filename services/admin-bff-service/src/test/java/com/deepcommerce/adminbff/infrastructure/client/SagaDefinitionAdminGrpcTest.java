package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.saga.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class SagaDefinitionAdminGrpcTest extends AdminGrpcContract<SagaDefinitionAdminClient> {
    SagaDefinitionAdminGrpcTest() {
        super(new SagaDefinitionAdminClient(), SagaDefinitionAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listSagaDefinitions() throws IOException {
        var request = ListSagaDefinitionsRequest.newBuilder().setPage(3).setSize(17).setActive(true).build();
        var first = SagaDefinition.newBuilder().setId(431L).build();
        var second = SagaDefinition.newBuilder().setId(207L).build();
        var reply = ListSagaDefinitionsResponse.newBuilder()
                .addDefinitions(first).addDefinitions(second).build();
        check(SagaDefinitionAdminServiceGrpc.getListSagaDefinitionsMethod(), request, reply,
                () -> client.listSagaDefinitions(3, 17, true),
                List.of(first, second), List.of());
    }

    @Test
    void getSagaDefinition() throws IOException {
        var request = GetSagaDefinitionRequest.newBuilder().setId(431L).build();
        var reply = SagaDefinition.newBuilder().setId(431L).build();
        check(SagaDefinitionAdminServiceGrpc.getGetSagaDefinitionMethod(), request, reply,
                () -> client.getSagaDefinition(431L),
                reply, null);
    }

    @Test
    void getSagaDefinitionDetail() throws IOException {
        var request = GetSagaDefinitionRequest.newBuilder().setId(431L).build();
        var reply = SagaDefinitionDetail.newBuilder().setId(431L).build();
        check(SagaDefinitionAdminServiceGrpc.getGetSagaDefinitionDetailMethod(), request, reply,
                () -> client.getSagaDefinitionDetail(431L),
                reply, null);
    }

    @Test
    void createSagaDefinition() throws IOException {
        var request = CreateSagaDefinitionRequest.newBuilder().setSagaType("saga-type-31")
                .setSagaName("saga-name-31").setYamlContent("yaml-content-31")
                .setTriggerEvents("trigger-events-31").build();
        var reply = SagaDefinition.newBuilder().setId(431L).build();
        check(SagaDefinitionAdminServiceGrpc.getCreateSagaDefinitionMethod(), request, reply,
                () -> client.createSagaDefinition(request),
                reply, null);
    }

    @Test
    void updateSagaDefinition() throws IOException {
        var request = UpdateSagaDefinitionRequest.newBuilder().setId(431L).setSagaType("saga-type-31")
                .setSagaName("saga-name-31").setYamlContent("yaml-content-31").build();
        var reply = SagaDefinition.newBuilder().setId(431L).build();
        check(SagaDefinitionAdminServiceGrpc.getUpdateSagaDefinitionMethod(), request, reply,
                () -> client.updateSagaDefinition(request),
                reply, null);
    }

    @Test
    void deleteSagaDefinition() throws IOException {
        var request = DeleteSagaDefinitionRequest.newBuilder().setId(431L).build();
        var reply = DeleteSagaDefinitionResponse.newBuilder().setSuccess(true).build();
        check(SagaDefinitionAdminServiceGrpc.getDeleteSagaDefinitionMethod(), request, reply,
                () -> client.deleteSagaDefinition(431L),
                true, false);
    }
}
