package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.inventory.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class InventoryAdminGrpcTest extends AdminGrpcContract<InventoryAdminClient> {
    InventoryAdminGrpcTest() {
        super(new InventoryAdminClient(), InventoryAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listStocks() throws IOException {
        var request = ListStocksRequest.newBuilder().setPage(3).setSize(17).setSku("SKU-19")
                .setWarehouseCode("WH-3").build();
        var first = Stock.newBuilder().setId(431L).build();
        var second = Stock.newBuilder().setId(207L).build();
        var reply = ListStocksResponse.newBuilder()
                .addStocks(first).addStocks(second).build();
        check(InventoryAdminServiceGrpc.getListStocksMethod(), request, reply,
                () -> client.listStocks(3, 17, "SKU-19", "WH-3"),
                List.of(first, second), List.of());
    }

    @Test
    void getStock() throws IOException {
        var request = GetStockRequest.newBuilder().setId(431L).build();
        var reply = Stock.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getGetStockMethod(), request, reply,
                () -> client.getStock(431L),
                reply, null);
    }

    @Test
    void updateStock() throws IOException {
        var request = UpdateStockRequest.newBuilder().setId(431L).setSku("SKU-19")
                .setWarehouseCode("WH-3").setAvailableQty(11).build();
        var reply = Stock.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getUpdateStockMethod(), request, reply,
                () -> client.updateStock(request),
                reply, null);
    }

    @Test
    void listReservations() throws IOException {
        var request = ListReservationsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setOrderNo("ORD-431").build();
        var first = Reservation.newBuilder().setId(431L).build();
        var second = Reservation.newBuilder().setId(207L).build();
        var reply = ListReservationsResponse.newBuilder()
                .addReservations(first).addReservations(second).build();
        check(InventoryAdminServiceGrpc.getListReservationsMethod(), request, reply,
                () -> client.listReservations(3, 17, "OPEN", "ORD-431"),
                List.of(first, second), List.of());
    }

    @Test
    void getReservation() throws IOException {
        var request = GetReservationRequest.newBuilder().setId(431L).build();
        var reply = Reservation.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getGetReservationMethod(), request, reply,
                () -> client.getReservation(431L),
                reply, null);
    }

    @Test
    void createReservation() throws IOException {
        var request = CreateReservationRequest.newBuilder().setReservationNo("reservation-no-31")
                .setOrderNo("ORD-431").setSku("SKU-19").setQuantity(7).build();
        var reply = Reservation.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getCreateReservationMethod(), request, reply,
                () -> client.createReservation(request),
                reply, null);
    }

    @Test
    void updateReservation() throws IOException {
        var request = UpdateReservationRequest.newBuilder().setId(431L)
                .setReservationNo("reservation-no-31").setOrderNo("ORD-431").setSku("SKU-19").build();
        var reply = Reservation.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getUpdateReservationMethod(), request, reply,
                () -> client.updateReservation(request),
                reply, null);
    }

    @Test
    void cancelReservation() throws IOException {
        var request = CancelReservationRequest.newBuilder().setId(431L).build();
        var reply = Reservation.newBuilder().setId(431L).build();
        check(InventoryAdminServiceGrpc.getCancelReservationMethod(), request, reply,
                () -> client.cancelReservation(431L),
                reply, null);
    }
}
