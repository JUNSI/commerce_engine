package com.deepcommerce.subscription.domain.repository;

import com.deepcommerce.subscription.domain.entity.Subscription;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    Optional<Subscription> findBySubscriptionNo(String subscriptionNo);

    Page<Subscription> findByCustomerId(String customerId, Pageable pageable);

    List<Subscription> findByStatusAndNextBillingAtLessThanEqual(String status, LocalDateTime date);

    List<Subscription> findByCustomerIdAndStatus(String customerId, String status);
}
