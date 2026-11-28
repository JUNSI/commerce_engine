package com.deepcommerce.order.domain.repository;

import com.deepcommerce.order.domain.entity.OrderIdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrderIdempotencyRepository extends JpaRepository<OrderIdempotencyRecord, Long> {
    Optional<OrderIdempotencyRecord> findByBizKey(String bizKey);
}
