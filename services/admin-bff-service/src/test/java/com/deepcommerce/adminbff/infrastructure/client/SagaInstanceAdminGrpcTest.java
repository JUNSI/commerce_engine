package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.saga.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class SagaInstanceAdminGrpcTest extends AdminGrpcContract<SagaInstanceAdminClient> {
    SagaInstanceAdminGrpcTest() {
        super(new SagaInstanceAdminClient(), SagaInstanceAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listSagaInstances() throws IOException {
        var request = ListSagaInstancesRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN").build();
        var first = SagaInstance.newBuilder().setId(431L).build();
        var second = SagaInstance.newBuilder().setId(207L).build();
        var reply = ListSagaInstancesResponse.newBuilder()
                .addInstances(first).addInstances(second).build();
        check(SagaInstanceAdminServiceGrpc.getListSagaInstancesMethod(), request, reply,
                () -> client.listSagaInstances(3, 17, "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void getSagaInstance() throws IOException {
        var request = GetSagaInstanceRequest.newBuilder().setId(431L).build();
        var reply = SagaInstance.newBuilder().setId(431L).build();
        check(SagaInstanceAdminServiceGrpc.getGetSagaInstanceMethod(), request, reply,
                () -> client.getSagaInstance(431L),
                reply, null);
    }

    @Test
    void getSagaInstanceByOrderNo() throws IOException {
        var request = GetSagaInstanceByOrderNoRequest.newBuilder().setOrderNo("ORD-431").build();
        var first = SagaInstance.newBuilder().setId(431L).build();
        var second = SagaInstance.newBuilder().setId(207L).build();
        var reply = ListSagaInstancesResponse.newBuilder()
                .addInstances(first).addInstances(second).build();
        check(SagaInstanceAdminServiceGrpc.getGetSagaInstanceByOrderNoMethod(), request, reply,
                () -> client.getSagaInstanceByOrderNo("ORD-431"),
                List.of(first, second), List.of());
    }

    @Test
    void getSagaInstanceDetail() throws IOException {
        var request = GetSagaInstanceRequest.newBuilder().setId(431L).build();
        var reply = SagaDetail.newBuilder().setSaga(SagaInstance.newBuilder().setId(431L)).build();
        check(SagaInstanceAdminServiceGrpc.getGetSagaInstanceDetailMethod(), request, reply,
                () -> client.getSagaInstanceDetail(431L),
                reply, null);
    }
}
