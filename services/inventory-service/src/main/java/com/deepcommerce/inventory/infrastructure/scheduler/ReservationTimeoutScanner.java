package com.deepcommerce.inventory.infrastructure.scheduler;

import com.deepcommerce.inventory.application.service.StockService;
import com.deepcommerce.inventory.domain.entity.Reservation;
import com.deepcommerce.inventory.domain.entity.ReservationStatus;
import com.deepcommerce.inventory.domain.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Scans for expired ACTIVE reservations and auto-releases them.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationTimeoutScanner {

    private final ReservationRepository reservationRepository;
    private final StockService stockService;

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void scanAndReleaseExpiredReservations() {
        LocalDateTime now = LocalDateTime.now();
        List<Reservation> expired = reservationRepository.findByStatusAndExpireAtBefore(ReservationStatus.RESERVED.getValue(), now);

        if (expired.isEmpty()) {
            return;
        }

        log.info("Found {} expired reservations to release", expired.size());
        for (Reservation reservation : expired) {
            try {
                stockService.release(reservation.getReservationNo(), "Expired by scheduler");
                log.info("Auto-released expired reservation {}", reservation.getReservationNo());
            } catch (Exception e) {
                log.error("Failed to auto-release expired reservation {}: {}",
                        reservation.getReservationNo(), e.getMessage());
            }
        }
    }
}
