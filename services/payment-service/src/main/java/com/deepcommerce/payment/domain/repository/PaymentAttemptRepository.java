package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {
    List<PaymentAttempt> findByTenantIdAndIntentNoOrderByCreatedAtAsc(String tenantId, String intentNo);
    Optional<PaymentAttempt> findByTenantIdAndIntentNoAndAttemptNo(String tenantId, String intentNo, String attemptNo);
    Optional<PaymentAttempt> findByTenantIdAndIntentNoAndIdempotencyKey(String tenantId, String intentNo, String idempotencyKey);
    Optional<PaymentAttempt> findFirstByTenantIdAndIntentNoOrderByCreatedAtDesc(String tenantId, String intentNo);
}
