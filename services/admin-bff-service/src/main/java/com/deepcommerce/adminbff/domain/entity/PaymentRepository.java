package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderNo(String orderNo);
    List<Payment> findByStatusOrderByCreatedAtDesc(String status);

    @Query("SELECT COUNT(p) FROM Payment p WHERE p.createdAt >= ?1")
    long countByCreatedAtAfter(LocalDateTime since);

    @Query("SELECT COUNT(p) FROM Payment p WHERE p.status = ?1 AND p.createdAt >= ?2")
    long countByStatusAndCreatedAtAfter(String status, LocalDateTime since);
}
