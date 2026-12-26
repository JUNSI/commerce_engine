package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.store.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class StoreAdminGrpcTest extends AdminGrpcContract<StoreAdminClient> {
    StoreAdminGrpcTest() {
        super(new StoreAdminClient(), StoreAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listStores() throws IOException {
        var request = ListStoresRequest.newBuilder().setPage(3).setSize(17).setCountry("CN")
                .setActive(true).build();
        var first = Store.newBuilder().setId(431L).build();
        var second = Store.newBuilder().setId(207L).build();
        var reply = ListStoresResponse.newBuilder()
                .addStores(first).addStores(second).build();
        check(StoreAdminServiceGrpc.getListStoresMethod(), request, reply,
                () -> client.listStores(3, 17, "CN", true),
                List.of(first, second), List.of());
    }

    @Test
    void getStore() throws IOException {
        var request = GetStoreRequest.newBuilder().setId(431L).build();
        var reply = Store.newBuilder().setId(431L).build();
        check(StoreAdminServiceGrpc.getGetStoreMethod(), request, reply,
                () -> client.getStore(431L),
                reply, null);
    }

    @Test
    void createStore() throws IOException {
        var request = CreateStoreRequest.newBuilder().setBoutiqueCode("boutique-code-31")
                .setSemCode("sem-code-31").setCrmCode("crm-code-31").setName("name-31").build();
        var reply = Store.newBuilder().setId(431L).build();
        check(StoreAdminServiceGrpc.getCreateStoreMethod(), request, reply,
                () -> client.createStore(request),
                reply, null);
    }

    @Test
    void updateStore() throws IOException {
        var request = UpdateStoreRequest.newBuilder().setId(431L).setBoutiqueCode("boutique-code-31")
                .setSemCode("sem-code-31").setCrmCode("crm-code-31").build();
        var reply = Store.newBuilder().setId(431L).build();
        check(StoreAdminServiceGrpc.getUpdateStoreMethod(), request, reply,
                () -> client.updateStore(request),
                reply, null);
    }

    @Test
    void deleteStore() throws IOException {
        var request = DeleteStoreRequest.newBuilder().setId(431L).build();
        var reply = DeleteStoreResponse.newBuilder().setSuccess(true).build();
        check(StoreAdminServiceGrpc.getDeleteStoreMethod(), request, reply,
                () -> client.deleteStore(431L),
                true, false);
    }
}
