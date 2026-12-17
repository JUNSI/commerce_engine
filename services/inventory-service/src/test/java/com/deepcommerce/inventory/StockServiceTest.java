package com.deepcommerce.inventory;

import com.deepcommerce.inventory.adapter.amqp.InventoryEventPublisher;
import com.deepcommerce.inventory.application.service.StockService;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.inventory.domain.entity.ReservationStatus;
import com.deepcommerce.inventory.domain.entity.Stock;
import com.deepcommerce.inventory.domain.repository.BackInStockRepository;
import com.deepcommerce.inventory.domain.repository.ReservationRepository;
import com.deepcommerce.inventory.domain.repository.StockRepository;
import com.deepcommerce.inventory.infrastructure.redis.StockRedisService;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock private StockRepository stockRepository;
    @Mock private ReservationRepository reservationRepository;
    @Mock private BackInStockRepository backInStockRepository;
    @Mock private StockRedisService stockRedisService;
    @Mock private InventoryEventPublisher eventPublisher;

    @InjectMocks
    private StockService stockService;

    @Test
    void reservationStateMachineMustNotAcceptUnrecognizedWireLabels() {
        assertThat(ReservationStatus.RESERVED.canTransitionTo(ReservationStatus.CONFIRMED)).isTrue();
        assertThat(ReservationStatus.CONFIRMED.canTransitionTo(ReservationStatus.RELEASED)).isFalse();
        for (String legacy : List.of("ACTIVE", "CONVERTED")) {
            assertThatThrownBy(() -> ReservationStatus.fromValue(legacy))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ========== Create Stock ==========

    @Test
    void shouldCreateStockAndSyncToRedis() {
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Stock stock = stockService.createStock("SKU001", "WH01", 100);

        assertThat(stock.getSkuId()).isEqualTo("SKU001");
        assertThat(stock.getAvailable()).isEqualTo(100);
        assertThat(stock.getReserved()).isEqualTo(0);
        assertThat(stock.getConfirmed()).isEqualTo(0);
        verify(stockRedisService).syncToRedis("SKU001", 100, 0, 0);
        verify(eventPublisher).publishStockCreated("SKU001", "WH01", 100);
    }

    // ========== Reserve ==========

    @Test
    void shouldReserveStockSuccessfully() {
        Stock stock = createStock("SKU001", 100, 0, 0);
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Reservation reservation = stockService.reserve("SKU001", 10, "WEB", "ORD001", 30);

        assertThat(reservation.getSku()).isEqualTo("SKU001");
        assertThat(reservation.getQuantity()).isEqualTo(10);
        assertThat(reservation.getStatus()).isEqualTo("RESERVED");
        assertThat(reservation.getReservationNo()).startsWith("RES");
        assertThat(stock.getAvailable()).isEqualTo(90);
        assertThat(stock.getReserved()).isEqualTo(10);
        assertThat(stock.getConfirmed()).isZero();
        verify(stockRedisService).syncToRedis("SKU001", 90, 10, 0);
        verify(stockRedisService).reserve("SKU001", 10);
        verify(eventPublisher).publishStockReserved(eq("SKU001"), any(), eq(10), eq("ORD001"));
    }

    @Test
    void shouldThrowWhenInsufficientStock() {
        Stock stock = createStock("SKU001", 5, 0, 0);
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));

        assertThatThrownBy(() -> stockService.reserve("SKU001", 10, "WEB", "ORD001", 30))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Insufficient inventory");

        verify(stockRedisService).release("SKU001", 10); // compensation
    }

    // ========== Release ==========

    @Test
    void shouldReleaseReservation() {
        Stock stock = createStock("SKU001", 90, 10, 0);
        Reservation reservation = createReservation("RES001", "SKU001", 10, "RESERVED");
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        stockService.release("RES001", "Customer cancelled");

        assertThat(stock.getAvailable()).isEqualTo(100);
        assertThat(stock.getReserved()).isEqualTo(0);
        assertThat(reservation.getStatus()).isEqualTo("RELEASED");
        verify(eventPublisher).publishStockReleased("SKU001", "RES001", 10, "Customer cancelled");
    }

    @Test
    void shouldNotReleaseAlreadyConvertedReservation() {
        Reservation reservation = createReservation("RES001", "SKU001", 10, "CONFIRMED");
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));

        stockService.release("RES001", "test");

        verify(stockRedisService, never()).release(any(), anyInt());
        assertThat(reservation.getStatus()).isEqualTo("CONFIRMED");
        verify(reservationRepository, never()).save(any());
        verifyNoInteractions(stockRepository, eventPublisher);
    }

    // ========== Convert Hold ==========

    @Test
    void shouldConvertHoldSuccessfully() {
        Stock stock = createStock("SKU001", 90, 10, 0);
        Reservation reservation = createReservation("RES001", "SKU001", 10, "RESERVED");
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Reservation result = stockService.convertHold("RES001");

        assertThat(stock.getReserved()).isEqualTo(0);
        assertThat(stock.getConfirmed()).isEqualTo(10);
        assertThat(result.getStatus()).isEqualTo("CONFIRMED");
        verify(eventPublisher).publishStockConverted("SKU001", "RES001", 10);
    }

    @Test
    void shouldThrowWhenConvertNonActiveReservation() {
        Reservation reservation = createReservation("RES001", "SKU001", 10, "RELEASED");
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));

        assertThatThrownBy(() -> stockService.convertHold("RES001"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("cannot transition");
    }

    // ========== Extend Reservation ==========

    @Test
    void shouldExtendActiveReservation() {
        Reservation reservation = createReservation("RES001", "SKU001", 10, "RESERVED");
        reservation.setExpireAt(LocalDateTime.now().plusMinutes(30));
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));
        when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        LocalDateTime newExpiry = LocalDateTime.now().plusHours(2);
        Reservation result = stockService.extendReservation("RES001", newExpiry);

        assertThat(result.getExpireAt()).isEqualTo(newExpiry);
    }

    @Test
    void shouldThrowWhenExtendNonActiveReservation() {
        Reservation reservation = createReservation("RES001", "SKU001", 10, "RELEASED");
        when(reservationRepository.findByReservationNo("RES001")).thenReturn(Optional.of(reservation));

        assertThatThrownBy(() -> stockService.extendReservation("RES001", LocalDateTime.now().plusHours(1)))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not active");
    }

    // ========== Deduct Locked ==========

    @Test
    void shouldDeductLockedStock() {
        Stock stock = createStock("SKU001", 90, 0, 10);
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        stockService.deductLocked("SKU001", 5);

        assertThat(stock.getConfirmed()).isEqualTo(5);
        verify(eventPublisher).publishStockDeducted("SKU001", 5);
    }

    @Test
    void shouldThrowWhenDeductExceedsLocked() {
        Stock stock = createStock("SKU001", 90, 0, 5);
        when(stockRedisService.exists("SKU001")).thenReturn(true);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));

        assertThatThrownBy(() -> stockService.deductLocked("SKU001", 10))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("less than deduct");
    }

    // ========== Adjust Stock ==========

    @Test
    void shouldIncreaseStock() {
        Stock stock = createStock("SKU001", 100, 0, 0);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Stock result = stockService.adjustStock("SKU001", 50, "Restock");

        assertThat(result.getAvailable()).isEqualTo(150);
        verify(eventPublisher).publishStockAdjusted("SKU001", 50, "Restock", 150);
    }

    @Test
    void shouldDecreaseStock() {
        Stock stock = createStock("SKU001", 100, 0, 0);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));
        when(stockRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Stock result = stockService.adjustStock("SKU001", -30, "Damage");

        assertThat(result.getAvailable()).isEqualTo(70);
    }

    @Test
    void shouldThrowWhenAdjustBelowZero() {
        Stock stock = createStock("SKU001", 10, 0, 0);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(stock));

        assertThatThrownBy(() -> stockService.adjustStock("SKU001", -20, "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("cannot be negative");
    }

    // ========== Query Availability ==========

    @Test
    void shouldQueryAvailabilityFromRedis() {
        when(stockRedisService.getAvailable("SKU001")).thenReturn(50);

        Map<String, Integer> result = stockService.queryAvailability(List.of("SKU001"));

        assertThat(result.get("SKU001")).isEqualTo(50);
    }

    @Test
    void shouldQueryAvailabilityFromDbWhenRedisMiss() {
        when(stockRedisService.getAvailable("SKU001")).thenReturn(null);
        when(stockRepository.findBySkuId("SKU001")).thenReturn(Optional.of(createStock("SKU001", 75, 0, 0)));

        Map<String, Integer> result = stockService.queryAvailability(List.of("SKU001"));

        assertThat(result.get("SKU001")).isEqualTo(75);
    }

    // ========== Expired Reservations ==========

    @Test
    void shouldFindExpiredReservations() {
        Reservation expired = createReservation("RES001", "SKU001", 10, "RESERVED");
        expired.setExpireAt(LocalDateTime.now().minusMinutes(1));
        when(reservationRepository.findByStatusAndExpireAtBefore(eq("RESERVED"), any()))
                .thenReturn(List.of(expired));

        List<Reservation> result = stockService.findExpiredReservations();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getReservationNo()).isEqualTo("RES001");
    }

    // ========== Helpers ==========

    private Stock createStock(String sku, int available, int reserved, int locked) {
        Stock stock = new Stock();
        stock.setId(1L);
        stock.setSkuId(sku);
        stock.setWarehouseCode("WH01");
        stock.setAvailable(available);
        stock.setReserved(reserved);
        stock.setConfirmed(locked);
        return stock;
    }

    private Reservation createReservation(String no, String sku, int qty, String status) {
        Reservation r = new Reservation();
        r.setId(1L);
        r.setReservationNo(no);
        r.setSku(sku);
        r.setQuantity(qty);
        r.setStatus(status);
        r.setOrderId("ORD001");
        r.setSource("WEB");
        r.setExpireAt(LocalDateTime.now().plusMinutes(30));
        return r;
    }
}
