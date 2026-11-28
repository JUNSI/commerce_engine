package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PaymentRuleRepository extends JpaRepository<PaymentRule, Long> {
    List<PaymentRule> findByActiveTrue();
}
