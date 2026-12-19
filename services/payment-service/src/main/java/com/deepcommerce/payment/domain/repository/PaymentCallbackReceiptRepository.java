package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentCallbackReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaymentCallbackReceiptRepository extends JpaRepository<PaymentCallbackReceipt, Long> {
    boolean existsByEventKey(String eventKey);
    Optional<PaymentCallbackReceipt> findByEventKey(String eventKey);
}
