package com.deepcommerce.store.adapter.grpc;

import com.deepcommerce.store.domain.entity.Store;
import com.deepcommerce.store.domain.repository.StoreRepository;
import com.deepcommerce.proto.store.CreateStoreRequest;
import com.deepcommerce.proto.store.DeleteStoreRequest;
import com.deepcommerce.proto.store.DeleteStoreResponse;
import com.deepcommerce.proto.store.GetStoreRequest;
import com.deepcommerce.proto.store.ListStoresRequest;
import com.deepcommerce.proto.store.ListStoresResponse;
import com.deepcommerce.proto.store.StoreAdminServiceGrpc;
import com.deepcommerce.proto.store.UpdateStoreRequest;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class StoreAdminGrpcService extends StoreAdminServiceGrpc.StoreAdminServiceImplBase {

    private final StoreRepository storeRepository;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_INSTANT;

    @Override
    public void listStores(ListStoresRequest request, StreamObserver<ListStoresResponse> responseObserver) {
        try {
            Pageable pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<Store> page;
            if (!request.getCountry().isEmpty() || request.getActive()) {
                List<Store> filtered = storeRepository.findAll().stream()
                        .filter(s -> request.getCountry().isEmpty() || request.getCountry().equals(s.getCountry()))
                        .filter(s -> !request.getActive() || s.isActive())
                        .toList();
                page = toPage(filtered, pr);
            } else {
                page = storeRepository.findAll(pr);
            }
            ListStoresResponse.Builder builder = ListStoresResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(s -> builder.addStores(toProto(s)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list stores", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getStore(GetStoreRequest request, StreamObserver<com.deepcommerce.proto.store.Store> responseObserver) {
        try {
            Store store = storeRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Store not found: " + request.getId()));
            responseObserver.onNext(toProto(store));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get store", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createStore(CreateStoreRequest request, StreamObserver<com.deepcommerce.proto.store.Store> responseObserver) {
        try {
            Store store = new Store();
            store.setBoutiqueCode(request.getBoutiqueCode());
            store.setSemCode(request.getSemCode());
            store.setCrmCode(request.getCrmCode());
            store.setName(request.getName());
            store.setCountry(request.getCountry());
            store.setCity(request.getCity());
            store.setAddress(request.getAddress());
            store.setPickup(request.getPickup());
            store.setBsaod(request.getBsaod());
            store.setServices(request.getServices());
            store.setAssortments(request.getAssortments());
            store.setGeoLat(request.getGeoLat());
            store.setGeoLng(request.getGeoLng());
            store.setLeadTime(request.getLeadTime());
            store.setActive(request.getActive());
            Store saved = storeRepository.save(store);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create store", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateStore(UpdateStoreRequest request, StreamObserver<com.deepcommerce.proto.store.Store> responseObserver) {
        try {
            Store store = storeRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Store not found: " + request.getId()));
            if (!request.getBoutiqueCode().isEmpty()) store.setBoutiqueCode(request.getBoutiqueCode());
            if (!request.getSemCode().isEmpty()) store.setSemCode(request.getSemCode());
            if (!request.getCrmCode().isEmpty()) store.setCrmCode(request.getCrmCode());
            if (!request.getName().isEmpty()) store.setName(request.getName());
            if (!request.getCountry().isEmpty()) store.setCountry(request.getCountry());
            if (!request.getCity().isEmpty()) store.setCity(request.getCity());
            if (!request.getAddress().isEmpty()) store.setAddress(request.getAddress());
            store.setPickup(request.getPickup());
            store.setBsaod(request.getBsaod());
            if (!request.getServices().isEmpty()) store.setServices(request.getServices());
            if (!request.getAssortments().isEmpty()) store.setAssortments(request.getAssortments());
            store.setGeoLat(request.getGeoLat());
            store.setGeoLng(request.getGeoLng());
            store.setLeadTime(request.getLeadTime());
            store.setActive(request.getActive());
            Store saved = storeRepository.save(store);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update store", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteStore(DeleteStoreRequest request, StreamObserver<DeleteStoreResponse> responseObserver) {
        try {
            storeRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteStoreResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete store", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.store.Store toProto(Store store) {
        com.deepcommerce.proto.store.Store.Builder builder = com.deepcommerce.proto.store.Store.newBuilder()
                .setId(store.getId())
                .setBoutiqueCode(store.getBoutiqueCode() == null ? "" : store.getBoutiqueCode())
                .setSemCode(store.getSemCode() == null ? "" : store.getSemCode())
                .setCrmCode(store.getCrmCode() == null ? "" : store.getCrmCode())
                .setName(store.getName() == null ? "" : store.getName())
                .setCountry(store.getCountry() == null ? "" : store.getCountry())
                .setCity(store.getCity() == null ? "" : store.getCity())
                .setAddress(store.getAddress() == null ? "" : store.getAddress())
                .setPickup(store.isPickup())
                .setBsaod(store.isBsaod())
                .setServices(store.getServices() == null ? "" : store.getServices())
                .setAssortments(store.getAssortments() == null ? "" : store.getAssortments())
                .setGeoLat(store.getGeoLat() == null ? 0.0 : store.getGeoLat())
                .setGeoLng(store.getGeoLng() == null ? 0.0 : store.getGeoLng())
                .setLeadTime(store.getLeadTime() == null ? 0 : store.getLeadTime())
                .setActive(store.isActive());
        if (store.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(store.getCreatedAt()));
        }
        if (store.getUpdatedAt() != null) {
            builder.setUpdatedAt(DTF.format(store.getUpdatedAt()));
        }
        return builder.build();
    }

    private <T> Page<T> toPage(List<T> list, Pageable pageable) {
        int total = list.size();
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), total);
        List<T> content = start >= total ? List.of() : list.subList(start, end);
        return new PageImpl<>(content, pageable, total);
    }
}
