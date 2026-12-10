package com.deepcommerce.inventory.adapter.grpc;

import com.deepcommerce.inventory.application.service.StockService;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.inventory.domain.entity.Stock;
import com.deepcommerce.inventory.domain.repository.ReservationRepository;
import com.deepcommerce.inventory.domain.repository.StockRepository;
import com.deepcommerce.inventory.infrastructure.redis.StockRedisService;
import com.deepcommerce.proto.inventory.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class InventoryAdminGrpcService extends InventoryAdminServiceGrpc.InventoryAdminServiceImplBase {

    private final StockRepository stockRepository;
    private final ReservationRepository reservationRepository;
    private final StockService stockService;
    private final StockRedisService stockRedisService;

    @Override
    public void listStocks(ListStocksRequest request,
                           StreamObserver<ListStocksResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    Math.max(request.getPage(), 0),
                    request.getSize() > 0 ? request.getSize() : 20);
            Page<Stock> page;

            if (request.getSku() != null && !request.getSku().isEmpty()) {
                Stock stock = stockRepository.findBySkuId(request.getSku()).orElse(null);
                List<Stock> list = stock != null ? List.of(stock) : List.of();
                page = new org.springframework.data.domain.PageImpl<>(list, pageable, list.size());
            } else if (request.getWarehouseCode() != null && !request.getWarehouseCode().isEmpty()) {
                List<Stock> all = stockRepository.findAll();
                List<Stock> filtered = all.stream()
                        .filter(s -> request.getWarehouseCode().equals(s.getWarehouseCode()))
                        .collect(Collectors.toList());
                page = new org.springframework.data.domain.PageImpl<>(filtered, pageable, filtered.size());
            } else {
                page = stockRepository.findAll(pageable);
            }

            ListStocksResponse.Builder builder = ListStocksResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            for (Stock stock : page.getContent()) {
                builder.addStocks(toStockMessage(stock));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list stocks", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getStock(GetStockRequest request,
                         StreamObserver<com.deepcommerce.proto.inventory.Stock> responseObserver) {
        try {
            Stock stock = stockRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Stock not found: " + request.getId()));
            responseObserver.onNext(toStockMessage(stock));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get stock {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateStock(UpdateStockRequest request,
                            StreamObserver<com.deepcommerce.proto.inventory.Stock> responseObserver) {
        try {
            Stock stock = stockRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Stock not found: " + request.getId()));
            if (request.getSku() != null && !request.getSku().isEmpty()) {
                stock.setSkuId(request.getSku());
            }
            if (request.getWarehouseCode() != null && !request.getWarehouseCode().isEmpty()) {
                stock.setWarehouseCode(request.getWarehouseCode());
            }
            stock.setAvailable(request.getAvailableQty());
            stock.setReserved(request.getReservedQty());
            stock.setConfirmed(request.getLockedQty());
            Stock saved = stockRepository.save(stock);
            stockRedisService.syncToRedis(
                    saved.getSkuId(),
                    saved.getAvailable(),
                    saved.getReserved(),
                    saved.getConfirmed());
            responseObserver.onNext(toStockMessage(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update stock {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void listReservations(ListReservationsRequest request,
                                 StreamObserver<ListReservationsResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    Math.max(request.getPage(), 0),
                    request.getSize() > 0 ? request.getSize() : 20);
            Page<Reservation> page;

            if (request.getOrderNo() != null && !request.getOrderNo().isEmpty()) {
                List<Reservation> list = reservationRepository.findByOrderId(request.getOrderNo());
                page = new org.springframework.data.domain.PageImpl<>(list, pageable, list.size());
            } else if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                List<Reservation> all = reservationRepository.findAll();
                List<Reservation> filtered = all.stream()
                        .filter(r -> request.getStatus().equals(r.getStatus()))
                        .collect(Collectors.toList());
                page = new org.springframework.data.domain.PageImpl<>(filtered, pageable, filtered.size());
            } else {
                page = reservationRepository.findAll(pageable);
            }

            ListReservationsResponse.Builder builder = ListReservationsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            for (Reservation reservation : page.getContent()) {
                builder.addReservations(toReservationMessage(reservation));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list reservations", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getReservation(GetReservationRequest request,
                               StreamObserver<com.deepcommerce.proto.inventory.Reservation> responseObserver) {
        try {
            Reservation reservation = reservationRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Reservation not found: " + request.getId()));
            responseObserver.onNext(toReservationMessage(reservation));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get reservation {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createReservation(CreateReservationRequest request,
                                  StreamObserver<com.deepcommerce.proto.inventory.Reservation> responseObserver) {
        try {
            Reservation reservation = new Reservation();
            reservation.setReservationNo(request.getReservationNo() != null && !request.getReservationNo().isEmpty()
                    ? request.getReservationNo()
                    : "RES" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
            reservation.setOrderId(request.getOrderNo());
            reservation.setSku(request.getSku());
            reservation.setQuantity(request.getQuantity());
            reservation.setStatus(request.getStatus());
            reservation.setExpireAt(LocalDateTime.now().plusMinutes(30));
            Reservation saved = reservationRepository.save(reservation);
            responseObserver.onNext(toReservationMessage(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create reservation", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateReservation(UpdateReservationRequest request,
                                  StreamObserver<com.deepcommerce.proto.inventory.Reservation> responseObserver) {
        try {
            Reservation reservation = reservationRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Reservation not found: " + request.getId()));
            if (request.getReservationNo() != null && !request.getReservationNo().isEmpty()) {
                reservation.setReservationNo(request.getReservationNo());
            }
            if (request.getOrderNo() != null && !request.getOrderNo().isEmpty()) {
                reservation.setOrderId(request.getOrderNo());
            }
            if (request.getSku() != null && !request.getSku().isEmpty()) {
                reservation.setSku(request.getSku());
            }
            reservation.setQuantity(request.getQuantity());
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                reservation.setStatus(request.getStatus());
            }
            Reservation saved = reservationRepository.save(reservation);
            responseObserver.onNext(toReservationMessage(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update reservation {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void cancelReservation(CancelReservationRequest request,
                                  StreamObserver<com.deepcommerce.proto.inventory.Reservation> responseObserver) {
        try {
            Reservation reservation = reservationRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Reservation not found: " + request.getId()));
            stockService.release(reservation.getReservationNo(), "Admin cancel");
            Reservation updated = reservationRepository.findById(request.getId()).orElse(reservation);
            responseObserver.onNext(toReservationMessage(updated));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to cancel reservation {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.inventory.Stock toStockMessage(Stock stock) {
        com.deepcommerce.proto.inventory.Stock.Builder builder = com.deepcommerce.proto.inventory.Stock.newBuilder()
                .setId(stock.getId() != null ? stock.getId() : 0L)
                .setSku(stock.getSkuId() != null ? stock.getSkuId() : "")
                .setWarehouseCode(stock.getWarehouseCode() != null ? stock.getWarehouseCode() : "")
                .setAvailableQty(stock.getAvailable() != null ? stock.getAvailable() : 0)
                .setReservedQty(stock.getReserved() != null ? stock.getReserved() : 0)
                .setLockedQty(stock.getConfirmed() != null ? stock.getConfirmed() : 0)
                .setVersion(stock.getVersion() != null ? stock.getVersion().intValue() : 0);
        if (stock.getCreatedAt() != null) {
            builder.setCreatedAt(stock.getCreatedAt().toString());
        }
        if (stock.getUpdatedAt() != null) {
            builder.setUpdatedAt(stock.getUpdatedAt().toString());
        }
        return builder.build();
    }

    private com.deepcommerce.proto.inventory.Reservation toReservationMessage(Reservation reservation) {
        com.deepcommerce.proto.inventory.Reservation.Builder builder = com.deepcommerce.proto.inventory.Reservation.newBuilder()
                .setId(reservation.getId() != null ? reservation.getId() : 0L)
                .setReservationNo(reservation.getReservationNo() != null ? reservation.getReservationNo() : "")
                .setOrderNo(reservation.getOrderId() != null ? reservation.getOrderId() : "")
                .setSku(reservation.getSku() != null ? reservation.getSku() : "")
                .setQuantity(reservation.getQuantity() != null ? reservation.getQuantity() : 0)
                .setStatus(reservation.getStatus() != null ? reservation.getStatus() : "")
                .setWarehouseCode("");
        if (reservation.getCreatedAt() != null) {
            builder.setCreatedAt(reservation.getCreatedAt().toString());
        }
        if (reservation.getUpdatedAt() != null) {
            builder.setUpdatedAt(reservation.getUpdatedAt().toString());
        }
        return builder.build();
    }
}
