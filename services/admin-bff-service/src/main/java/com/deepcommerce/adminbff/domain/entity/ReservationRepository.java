package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {
    List<Reservation> findByOrderNo(String orderNo);
    List<Reservation> findBySku(String sku);
    List<Reservation> findByStatus(String status);
}
