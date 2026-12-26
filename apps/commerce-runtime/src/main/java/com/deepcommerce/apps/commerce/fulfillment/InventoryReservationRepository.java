package com.deepcommerce.apps.commerce.fulfillment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface InventoryReservationRepository extends JpaRepository<InventoryReservation, Long> {
    Optional<InventoryReservation> findByTenantIdAndReservationNo(String tenantId, String reservationNo);

    List<InventoryReservation> findByTenantIdAndOrderNoOrderByCreatedAtAsc(String tenantId, String orderNo);

    List<InventoryReservation> findByTenantIdAndOrderNoAndStatus(String tenantId, String orderNo, String status);

    List<InventoryReservation> findByTenantIdAndStatusAndExpiresAtBefore(
        String tenantId, String status, LocalDateTime cutoff);

    List<InventoryReservation> findByStatusAndExpiresAtBefore(String status, LocalDateTime cutoff);
}
