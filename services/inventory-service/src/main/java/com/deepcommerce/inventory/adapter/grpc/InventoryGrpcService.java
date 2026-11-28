package com.deepcommerce.inventory.adapter.grpc;

import com.deepcommerce.inventory.application.service.StockService;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.proto.inventory.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class InventoryGrpcService extends InventoryServiceGrpc.InventoryServiceImplBase {

    private final StockService stockService;

    @Override
    public void reserve(ReserveRequest request,
                        StreamObserver<InventoryResponse> responseObserver) {
        try {
            Reservation reservation = stockService.reserve(
                    request.getSkuId(),
                    request.getQuantity(),
                    request.getSource(),
                    null,
                    30
            );
            InventoryResponse response = InventoryResponse.newBuilder()
                    .setReservationId(reservation.getReservationNo())
                    .setStatus("RESERVED")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Reserve failed for sku {} qty {}", request.getSkuId(), request.getQuantity(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void release(ReleaseRequest request,
                        StreamObserver<InventoryResponse> responseObserver) {
        try {
            stockService.release(request.getReservationId(), "gRPC release");
            InventoryResponse response = InventoryResponse.newBuilder()
                    .setReservationId(request.getReservationId())
                    .setStatus("RELEASED")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Release failed for reservation {}", request.getReservationId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void convertHold(ConvertHoldRequest request,
                            StreamObserver<InventoryResponse> responseObserver) {
        try {
            Reservation reservation = stockService.convertHold(request.getHoldId());
            InventoryResponse response = InventoryResponse.newBuilder()
                    .setReservationId(reservation.getReservationNo())
                    .setStatus("CONFIRMED")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("ConvertHold failed for hold {}", request.getHoldId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void extendReservation(ExtendRequest request,
                                  StreamObserver<InventoryResponse> responseObserver) {
        try {
            LocalDateTime extendTo = LocalDateTime.now().plusHours(request.getHours());
            stockService.extendReservation(request.getReservationId(), extendTo);
            InventoryResponse response = InventoryResponse.newBuilder()
                    .setReservationId(request.getReservationId())
                    .setStatus("EXTENDED")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("ExtendReservation failed for {}", request.getReservationId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }
}
