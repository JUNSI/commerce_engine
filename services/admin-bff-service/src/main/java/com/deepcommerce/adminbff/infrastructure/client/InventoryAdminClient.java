package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.inventory.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class InventoryAdminClient {

    @GrpcClient("inventory-service")
    private InventoryAdminServiceGrpc.InventoryAdminServiceBlockingStub inventoryStub;

    public List<Stock> listStocks(int page, int size, String sku, String warehouseCode) {
        try {
            ListStocksRequest.Builder builder = ListStocksRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (sku != null) builder.setSku(sku);
            if (warehouseCode != null) builder.setWarehouseCode(warehouseCode);
            return inventoryStub.listStocks(builder.build()).getStocksList();
        } catch (Exception e) {
            log.warn("Failed to list stocks: {}", e.getMessage());
            return List.of();
        }
    }

    public Stock getStock(Long id) {
        try {
            GetStockRequest req = GetStockRequest.newBuilder().setId(id).build();
            return inventoryStub.getStock(req);
        } catch (Exception e) {
            log.warn("Failed to get stock: {}", e.getMessage());
            return null;
        }
    }

    public Stock updateStock(UpdateStockRequest req) {
        try {
            return inventoryStub.updateStock(req);
        } catch (Exception e) {
            log.warn("Failed to update stock: {}", e.getMessage());
            return null;
        }
    }

    public List<Reservation> listReservations(int page, int size, String status, String orderNo) {
        try {
            ListReservationsRequest.Builder builder = ListReservationsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (orderNo != null) builder.setOrderNo(orderNo);
            return inventoryStub.listReservations(builder.build()).getReservationsList();
        } catch (Exception e) {
            log.warn("Failed to list reservations: {}", e.getMessage());
            return List.of();
        }
    }

    public Reservation getReservation(Long id) {
        try {
            GetReservationRequest req = GetReservationRequest.newBuilder().setId(id).build();
            return inventoryStub.getReservation(req);
        } catch (Exception e) {
            log.warn("Failed to get reservation: {}", e.getMessage());
            return null;
        }
    }

    public Reservation createReservation(CreateReservationRequest req) {
        try {
            return inventoryStub.createReservation(req);
        } catch (Exception e) {
            log.warn("Failed to create reservation: {}", e.getMessage());
            return null;
        }
    }

    public Reservation updateReservation(UpdateReservationRequest req) {
        try {
            return inventoryStub.updateReservation(req);
        } catch (Exception e) {
            log.warn("Failed to update reservation: {}", e.getMessage());
            return null;
        }
    }

    public Reservation cancelReservation(Long id) {
        try {
            CancelReservationRequest req = CancelReservationRequest.newBuilder().setId(id).build();
            return inventoryStub.cancelReservation(req);
        } catch (Exception e) {
            log.warn("Failed to cancel reservation: {}", e.getMessage());
            return null;
        }
    }
}
