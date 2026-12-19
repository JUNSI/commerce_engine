package com.deepcommerce.configuration.adapter.grpc;

import com.deepcommerce.proto.configuration.*;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;

/**
 * The legacy contract carries neither verified operator context nor an active workspace.
 * Keep the RPCs addressable during migration, without giving them an unscoped repository.
 */
@GrpcService
public class ConfigEntryAdminGrpcService extends ConfigEntryAdminServiceGrpc.ConfigEntryAdminServiceImplBase {
    private static void deny(StreamObserver<?> observer) {
        observer.onError(Status.PERMISSION_DENIED.withDescription("Verified Management workspace required")
                .asRuntimeException());
    }

    @Override
    public void listConfigEntries(ListConfigEntriesRequest request, StreamObserver<ListConfigEntriesResponse> responseObserver) {
        deny(responseObserver);
    }

    @Override
    public void getConfigEntry(GetConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        deny(responseObserver);
    }

    @Override
    public void createConfigEntry(CreateConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        deny(responseObserver);
    }

    @Override
    public void updateConfigEntry(UpdateConfigEntryRequest request, StreamObserver<com.deepcommerce.proto.configuration.ConfigEntry> responseObserver) {
        deny(responseObserver);
    }

    @Override
    public void deleteConfigEntry(DeleteConfigEntryRequest request, StreamObserver<DeleteConfigEntryResponse> responseObserver) {
        deny(responseObserver);
    }
}
