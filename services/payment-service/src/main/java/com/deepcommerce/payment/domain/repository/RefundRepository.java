package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.Refund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RefundRepository extends JpaRepository<Refund, Long> {
    java.util.Optional<Refund> findByRefundNo(String refundNo);
    List<Refund> findByPaymentId(Long paymentId);
}
