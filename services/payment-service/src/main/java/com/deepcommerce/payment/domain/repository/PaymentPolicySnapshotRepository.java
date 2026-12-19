package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentPolicySnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaymentPolicySnapshotRepository extends JpaRepository<PaymentPolicySnapshot, Long> {
    Optional<PaymentPolicySnapshot> findByReleaseNo(String releaseNo);
    Optional<PaymentPolicySnapshot> findFirstByScopeKeyOrderByVerifiedAtDesc(String scopeKey);
}
