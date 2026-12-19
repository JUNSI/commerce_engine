package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentIntent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, Long> {
    Optional<PaymentIntent> findByTenantIdAndIntentNo(String tenantId, String intentNo);
    Optional<PaymentIntent> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    List<PaymentIntent> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<PaymentIntent> findByTenantIdAndQuoteNoOrderByCreatedAtDesc(String tenantId, String quoteNo);
    List<PaymentIntent> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);
}
