package com.deepcommerce.inventory.adapter.web;

import com.deepcommerce.inventory.application.service.StockService;
import com.deepcommerce.inventory.domain.entity.BackInStockRegistration;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.inventory.domain.entity.Stock;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inventorys")
@RequiredArgsConstructor
public class StockController {
    private final StockService service;

    @GetMapping("/{id}")
    public Result<Stock> get(@PathVariable Long id) {
        Stock stock = service.findById(id);
        return Result.ok(stock, TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<Stock>> list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        Page<Stock> stocks = service.listStocks(pageable);
        return Result.ok(stocks, TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Stock> create(@RequestBody CreateStockRequest request) {
        Stock stock = service.createStock(request.sku(), request.warehouseCode(), request.availableQty());
        return Result.ok(stock, TraceContext.getOrCreate());
    }

    @PostMapping("/reserve")
    public Result<Reservation> reserve(@RequestBody ReserveRequest request) {
        Reservation reservation = service.reserve(
                request.sku(), request.quantity(), request.source(), request.orderId(), request.expireMinutes());
        return Result.ok(reservation, TraceContext.getOrCreate());
    }

    @PostMapping("/release")
    public Result<Void> release(@RequestBody ReleaseRequest request) {
        service.release(request.reservationNo(), request.reason());
        return Result.ok(TraceContext.getOrCreate());
    }

    @PostMapping("/convert-hold")
    public Result<Reservation> convertHold(@RequestBody ConvertHoldRequest request) {
        Reservation reservation = service.convertHold(request.reservationNo());
        return Result.ok(reservation, TraceContext.getOrCreate());
    }

    @PostMapping("/reservations/{reservationNo}/extend")
    public Result<Reservation> extendReservation(
            @PathVariable String reservationNo,
            @RequestBody ExtendRequest request) {
        Reservation reservation = service.extendReservation(reservationNo, request.extendTo());
        return Result.ok(reservation, TraceContext.getOrCreate());
    }

    @PostMapping("/adjust")
    public Result<Stock> adjust(@RequestBody AdjustRequest request) {
        Stock stock = service.adjustStock(request.sku(), request.delta(), request.reason());
        return Result.ok(stock, TraceContext.getOrCreate());
    }

    @GetMapping("/availability")
    public Result<Map<String, Integer>> availability(@RequestParam List<String> skuIds) {
        Map<String, Integer> result = service.queryAvailability(skuIds);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @PostMapping("/backinstock/registrations")
    public Result<BackInStockRegistration> registerBackInStock(@RequestBody BackInStockRequest request) {
        BackInStockRegistration reg = service.registerBackInStock(
                request.sku(), request.customerExternalId(), request.email(), request.channel());
        return Result.ok(reg, TraceContext.getOrCreate());
    }

    @GetMapping("/backinstock/registrations")
    public Result<List<BackInStockRegistration>> listBackInStock(
            @RequestParam(name = "sku", required = false) String sku,
            @RequestParam(name = "customerExternalId", required = false) String customerExternalId,
            @RequestParam(name = "status", required = false) String status) {
        List<BackInStockRegistration> list = service.listBackInStock(sku, customerExternalId, status);
        return Result.ok(list, TraceContext.getOrCreate());
    }

    @DeleteMapping("/backinstock/registrations/{id}")
    public Result<Void> cancelBackInStock(@PathVariable Long id) {
        service.cancelBackInStock(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    public record CreateStockRequest(String sku, String warehouseCode, int availableQty) {}
    public record ReserveRequest(String sku, int quantity, String source, String orderId, Integer expireMinutes) {}
    public record ReleaseRequest(String reservationNo, String reason) {}
    public record ConvertHoldRequest(String reservationNo) {}
    public record ExtendRequest(LocalDateTime extendTo) {}
    public record AdjustRequest(String sku, int delta, String reason) {}
    public record BackInStockRequest(String sku, String customerExternalId, String email, String channel) {}
}
