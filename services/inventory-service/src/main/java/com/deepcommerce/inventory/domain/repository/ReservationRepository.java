package com.deepcommerce.inventory.domain.repository;

import com.deepcommerce.inventory.domain.entity.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {
    Optional<Reservation> findByReservationNo(String reservationNo);
    List<Reservation> findBySkuAndStatus(String sku, String status);
    List<Reservation> findByStatusAndExpireAtBefore(String status, LocalDateTime now);
    List<Reservation> findByOrderId(String orderId);
}
