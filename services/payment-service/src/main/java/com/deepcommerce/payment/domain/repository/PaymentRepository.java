package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderNo(String orderNo);
    Page<Payment> findByStatus(String status, Pageable pageable);
    List<Payment> findByParentId(Long parentId);
    java.util.Optional<Payment> findByPaymentNo(String paymentNo);
    List<Payment> findByStatusAndExpiredAtBefore(String status, LocalDateTime before);
}
