package com.deepcommerce.inventory.application.service;

import com.deepcommerce.inventory.adapter.amqp.InventoryEventPublisher;
import com.deepcommerce.inventory.domain.entity.BackInStockRegistration;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.inventory.domain.entity.ReservationStatus;
import com.deepcommerce.inventory.domain.entity.Stock;
import com.deepcommerce.inventory.domain.repository.BackInStockRepository;
import com.deepcommerce.inventory.domain.repository.ReservationRepository;
import com.deepcommerce.inventory.domain.repository.StockRepository;
import com.deepcommerce.inventory.infrastructure.redis.StockRedisService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StockService {
    private final StockRepository stockRepository;
    private final ReservationRepository reservationRepository;
    private final BackInStockRepository backInStockRepository;
    private final StockRedisService stockRedisService;
    private final InventoryEventPublisher eventPublisher;

    public Stock findById(Long id) {
        return stockRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public Page<Stock> listStocks(Pageable pageable) {
        return stockRepository.findAll(pageable);
    }

    public Stock findBySkuId(String sku) {
        return stockRepository.findBySkuId(sku)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    @Transactional
    public Stock createStock(String sku, String warehouseCode, int availableQty) {
        Stock stock = new Stock();
        stock.setSkuId(sku);
        stock.setWarehouseCode(warehouseCode);
        stock.setAvailable(availableQty);
        stock.setReserved(0);
        stock.setConfirmed(0);
        Stock saved = stockRepository.save(stock);
        stockRedisService.syncToRedis(sku, availableQty, 0, 0);
        eventPublisher.publishStockCreated(sku, warehouseCode, availableQty);
        return saved;
    }

    @Transactional
    public Reservation reserve(String sku, int quantity, String source, String orderId, Integer expireMinutes) {
        // Phase 1: Redis atomic check & pre-deduct (high-concurrency guard)
        ensureRedisStockLoaded(sku);
        stockRedisService.reserve(sku, quantity);

        // Phase 2: DB transaction (source of truth)
        Stock stock = findBySkuId(sku);
        if (stock.getAvailable() < quantity) {
            // Compensate Redis if DB check fails (race condition between load and reserve)
            stockRedisService.release(sku, quantity);
            throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT);
        }
        stock.setAvailable(stock.getAvailable() - quantity);
        stock.setReserved(stock.getReserved() + quantity);
        stockRepository.save(stock);
        stockRedisService.syncToRedis(sku, stock.getAvailable(), stock.getReserved(), stock.getConfirmed());

        Reservation reservation = new Reservation();
        reservation.setReservationNo("RES" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        reservation.setSku(sku);
        reservation.setQuantity(quantity);
        reservation.setSource(source);
        reservation.setOrderId(orderId);
        reservation.setStatus(ReservationStatus.RESERVED.getValue());
        reservation.setExpireAt(LocalDateTime.now().plusMinutes(expireMinutes != null ? expireMinutes : 30));
        Reservation saved = reservationRepository.save(reservation);
        eventPublisher.publishStockReserved(sku, saved.getReservationNo(), quantity, orderId);
        return saved;
    }

    @Transactional
    public void release(String reservationNo, String reason) {
        Reservation reservation = reservationRepository.findByReservationNo(reservationNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Reservation not found: " + reservationNo));
        ReservationStatus currentStatus = ReservationStatus.fromValue(reservation.getStatus());
        if (!currentStatus.canTransitionTo(ReservationStatus.RELEASED)) {
            log.warn("Reservation {} cannot transition from {} to RELEASED", reservationNo, currentStatus);
            return;
        }

        // Phase 1: Redis atomic release
        ensureRedisStockLoaded(reservation.getSku());
        stockRedisService.release(reservation.getSku(), reservation.getQuantity());

        // Phase 2: DB update
        Stock stock = findBySkuId(reservation.getSku());
        stock.setAvailable(stock.getAvailable() + reservation.getQuantity());
        stock.setReserved(stock.getReserved() - reservation.getQuantity());
        stockRepository.save(stock);
        stockRedisService.syncToRedis(stock.getSkuId(), stock.getAvailable(), stock.getReserved(), stock.getConfirmed());

        reservation.setStatus(ReservationStatus.RELEASED.getValue());
        reservation.setReason(reason);
        reservationRepository.save(reservation);
        eventPublisher.publishStockReleased(stock.getSkuId(), reservationNo, reservation.getQuantity(), reason);
    }

    @Transactional
    public Reservation convertHold(String reservationNo) {
        Reservation reservation = reservationRepository.findByReservationNo(reservationNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Reservation not found: " + reservationNo));
        ReservationStatus currentStatus = ReservationStatus.fromValue(reservation.getStatus());
        if (!currentStatus.canTransitionTo(ReservationStatus.CONFIRMED)) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED,
                    "Reservation cannot transition from " + currentStatus + " to CONVERTED");
        }

        // Phase 1: Redis atomic convert
        ensureRedisStockLoaded(reservation.getSku());
        stockRedisService.convertHold(reservation.getSku(), reservation.getQuantity());

        // Phase 2: DB update
        Stock stock = findBySkuId(reservation.getSku());
        if (stock.getReserved() < reservation.getQuantity()) {
            // Compensate Redis
            stockRedisService.reserve(reservation.getSku(), reservation.getQuantity());
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "Reserved quantity less than convert quantity");
        }
        stock.setReserved(stock.getReserved() - reservation.getQuantity());
        stock.setConfirmed(stock.getConfirmed() + reservation.getQuantity());
        stockRepository.save(stock);
        stockRedisService.syncToRedis(stock.getSkuId(), stock.getAvailable(), stock.getReserved(), stock.getConfirmed());

        reservation.setStatus(ReservationStatus.CONFIRMED.getValue());
        Reservation saved = reservationRepository.save(reservation);
        eventPublisher.publishStockConverted(stock.getSkuId(), reservationNo, saved.getQuantity());
        return saved;
    }

    @Transactional
    public Reservation extendReservation(String reservationNo, LocalDateTime extendTo) {
        Reservation reservation = reservationRepository.findByReservationNo(reservationNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Reservation not found: " + reservationNo));
        ReservationStatus currentStatus = ReservationStatus.fromValue(reservation.getStatus());
        if (currentStatus != ReservationStatus.RESERVED) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "Reservation is not active");
        }
        reservation.setExpireAt(extendTo);
        return reservationRepository.save(reservation);
    }

    @Transactional
    public void deductLocked(String sku, int quantity) {
        // Phase 1: Redis atomic deduct
        ensureRedisStockLoaded(sku);
        stockRedisService.deductLocked(sku, quantity);

        // Phase 2: DB update
        Stock stock = findBySkuId(sku);
        if (stock.getConfirmed() < quantity) {
            // Compensate Redis
            stockRedisService.syncToRedis(sku, stock.getAvailable(), stock.getReserved(), stock.getConfirmed());
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "Locked quantity less than deduct quantity");
        }
        stock.setConfirmed(stock.getConfirmed() - quantity);
        stockRepository.save(stock);
        stockRedisService.syncToRedis(sku, stock.getAvailable(), stock.getReserved(), stock.getConfirmed());
        eventPublisher.publishStockDeducted(sku, quantity);
    }

    private void ensureRedisStockLoaded(String sku) {
        if (!stockRedisService.exists(sku)) {
            Stock stock = stockRepository.findBySkuId(sku).orElse(null);
            if (stock != null) {
                stockRedisService.initStock(sku, stock.getAvailable(), stock.getReserved(), stock.getConfirmed());
            } else {
                stockRedisService.initStock(sku, 0, 0, 0);
            }
        }
    }

    @Transactional
    public Stock adjustStock(String sku, int delta, String reason) {
        Stock stock = findBySkuId(sku);
        int newQty = stock.getAvailable() + delta;
        if (newQty < 0) {
            throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT, "Adjusted quantity cannot be negative");
        }
        stock.setAvailable(newQty);
        stockRepository.save(stock);
        stockRedisService.syncToRedis(sku, stock.getAvailable(), stock.getReserved(), stock.getConfirmed());
        eventPublisher.publishStockAdjusted(sku, delta, reason, newQty);
        log.info("Stock adjusted for {}: delta={}, reason={}", sku, delta, reason);
        return stock;
    }

    public Map<String, Integer> queryAvailability(List<String> skuIds) {
        java.util.Map<String, Integer> result = new java.util.HashMap<>();
        for (String sku : skuIds) {
            Integer available = stockRedisService.getAvailable(sku);
            if (available == null) {
                Stock stock = stockRepository.findBySkuId(sku).orElse(null);
                available = stock != null ? stock.getAvailable() : 0;
            }
            result.put(sku, available);
        }
        return result;
    }

    @Transactional
    public BackInStockRegistration registerBackInStock(String sku, String customerExternalId, String email, String channel) {
        BackInStockRegistration reg = new BackInStockRegistration();
        reg.setSku(sku);
        reg.setCustomerExternalId(customerExternalId);
        reg.setEmail(email);
        reg.setChannel(channel);
        reg.setStatus("ACTIVE");
        return backInStockRepository.save(reg);
    }

    @Transactional
    public void cancelBackInStock(Long id) {
        BackInStockRegistration reg = backInStockRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        reg.setStatus("CANCELLED");
        backInStockRepository.save(reg);
    }

    public List<BackInStockRegistration> listBackInStock(String sku, String customerExternalId, String status) {
        if (sku != null && status != null) {
            return backInStockRepository.findBySkuAndStatus(sku, status);
        }
        if (customerExternalId != null) {
            return backInStockRepository.findByCustomerExternalId(customerExternalId);
        }
        return backInStockRepository.findAll();
    }

    public List<Reservation> findExpiredReservations() {
        return reservationRepository.findByStatusAndExpireAtBefore(ReservationStatus.RESERVED.getValue(), LocalDateTime.now());
    }
}
