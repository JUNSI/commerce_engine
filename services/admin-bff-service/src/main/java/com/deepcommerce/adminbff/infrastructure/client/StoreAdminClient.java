package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.store.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class StoreAdminClient {

    @GrpcClient("store-service")
    private StoreAdminServiceGrpc.StoreAdminServiceBlockingStub storeStub;

    public List<Store> listStores(int page, int size, String country, boolean active) {
        try {
            ListStoresRequest.Builder builder = ListStoresRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setActive(active);
            if (country != null) builder.setCountry(country);
            return storeStub.listStores(builder.build()).getStoresList();
        } catch (Exception e) {
            log.warn("Failed to list stores: {}", e.getMessage());
            return List.of();
        }
    }

    public List<Store> listStoresStrict(int page, int size, String country, boolean active) {
        try {
            ListStoresRequest.Builder builder = ListStoresRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setActive(active);
            if (country != null) builder.setCountry(country);
            return storeStub.listStores(builder.build()).getStoresList();
        } catch (Exception e) {
            log.warn("Failed to list stores: {}", e.getMessage());
            return null;
        }
    }

    public Store getStore(Long id) {
        try {
            GetStoreRequest req = GetStoreRequest.newBuilder().setId(id).build();
            return storeStub.getStore(req);
        } catch (Exception e) {
            log.warn("Failed to get store: {}", e.getMessage());
            return null;
        }
    }

    public Store createStore(CreateStoreRequest req) {
        try {
            return storeStub.createStore(req);
        } catch (Exception e) {
            log.warn("Failed to create store: {}", e.getMessage());
            return null;
        }
    }

    public Store updateStore(UpdateStoreRequest req) {
        try {
            return storeStub.updateStore(req);
        } catch (Exception e) {
            log.warn("Failed to update store: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteStore(Long id) {
        try {
            DeleteStoreRequest req = DeleteStoreRequest.newBuilder().setId(id).build();
            return storeStub.deleteStore(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete store: {}", e.getMessage());
            return false;
        }
    }
}
